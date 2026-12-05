package com.capsule.ops.service;

import com.capsule.ops.client.MixpanelClient;
import com.capsule.ops.client.SlackClient;
import com.capsule.ops.config.OpsProperties;
import com.capsule.ops.repository.OutboxRepository;
import com.capsule.ops.repository.OutboxRepository.Row;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

/**
 * 보낼 표를 비운다 (ADR 0056). 집기는 SKIP LOCKED라 서버가 여러 대여도 한 행은 한 번만 보낸다.
 * 실패하면 1 · 2 · 4 … 분(최대 1시간) 뒤 다시, 10번이면 포기. 업무와 떨어져 돌아 Mixpanel · Slack이 죽어도 답장은 그대로다
 */
@Service
@RequiredArgsConstructor
public class OutboxSender {

    private static final Logger log = LoggerFactory.getLogger(OutboxSender.class);

    /** 한 번에 집는 행 수 */
    static final int CLAIM = 200;

    private final OutboxRepository outbox;
    private final MixpanelClient mixpanel;
    private final SlackClient slack;
    private final OpsProperties props;

    @Scheduled(
            fixedDelayString = "${capsule.ops.send-interval:PT5S}",
            initialDelayString = "${capsule.ops.send-interval:PT5S}")
    public void drain() {
        // 보낼 수 있는 행(토큰 · 그 채널 이름이 있는 것)만 집는다. 보낼 수 없는 서버(예: 공용 DB를 같이 보는 로컬)가 집으면
        // 미루기만 하면서 attempts를 태워, 보낼 수 있는 서버의 전송이 늦거나 10번이면 잃는다
        List<String> keys = new ArrayList<>();
        if (props.mixpanel().on()) keys.add("MIXPANEL");
        for (String channel : OpsProperties.CHANNELS) if (props.slack().on(channel)) keys.add("SLACK:" + channel);
        List<Row> rows;
        try {
            rows = outbox.claim(CLAIM, keys);
        } catch (RuntimeException e) {
            log.warn("보낼 표 집기 실패: {}", e.toString());
            return;
        }
        if (rows.isEmpty()) return;
        sendMixpanel(rows.stream().filter(r -> "MIXPANEL".equals(r.sink())).toList());
        List<Row> slackRows =
                rows.stream().filter(r -> "SLACK".equals(r.sink())).toList();
        // Slack은 한 건씩(최대 15초)이라 느리면 빌림 시간(5분)을 넘겨 다른 서버가 같은 행을 다시 집는다(알림 두 번).
        // 예산을 넘으면 남은 행은 바로 다음 차례로 돌려놓는다
        long deadline = System.nanoTime() + SLACK_BUDGET.toNanos();
        for (int i = 0; i < slackRows.size(); i++) {
            if (System.nanoTime() > deadline) {
                outbox.later(ids(slackRows.subList(i, slackRows.size())), Duration.ZERO);
                return;
            }
            sendSlack(slackRows.get(i));
        }
    }

    /** 한 번 비우기에서 Slack에 쓰는 시간 (빌림 5분 - Mixpanel 최악 80초보다 짧게) */
    static final Duration SLACK_BUDGET = Duration.ofMinutes(2);

    private void sendMixpanel(List<Row> rows) {
        if (rows.isEmpty()) return;
        for (int i = 0; i < rows.size(); i += MixpanelClient.BATCH) {
            List<Row> batch = rows.subList(i, Math.min(rows.size(), i + MixpanelClient.BATCH));
            try {
                mixpanel.track(batch.stream().map(Row::payload).toList());
                outbox.sent(ids(batch));
            } catch (HttpClientErrorException e) {
                // 형식 오류(strict=1의 400)는 다시 보내도 같다: 포기하고 이유를 남긴다. 너무 잦으면(429)만 다시
                if (e.getStatusCode().value() == 429) {
                    outbox.later(ids(batch), backoff(batch.get(0).attempts()));
                } else {
                    log.warn(
                            "Mixpanel이 {}개를 거절해 포기: {} {}",
                            batch.size(),
                            e.getStatusCode(),
                            e.getResponseBodyAsString());
                    outbox.giveUp(ids(batch));
                }
            } catch (RuntimeException e) {
                log.warn(
                        "Mixpanel 보내기 실패 ({}개, {}번째 시도): {}",
                        batch.size(),
                        batch.get(0).attempts(),
                        e.getClass().getSimpleName());
                outbox.later(ids(batch), backoff(batch.get(0).attempts()));
            }
        }
    }

    private void sendSlack(Row row) {
        try {
            slack.post(props.slack().botToken(), props.slack().channel(row.target()), row.payload());
            outbox.sent(List.of(row.id()));
        } catch (RuntimeException e) {
            // HTTP 예외 글에는 요청(토큰)이 섞일 수 있어 종류만. Slack의 거절 이유(not_in_channel 등)는 남긴다
            log.warn(
                    "Slack 보내기 실패 ({}, {}번째 시도): {}",
                    row.target(),
                    row.attempts(),
                    e instanceof SlackClient.Rejected
                            ? e.getMessage()
                            : e.getClass().getSimpleName());
            outbox.later(List.of(row.id()), backoff(row.attempts()));
        }
    }

    /** 1 · 2 · 4 … 분, 최대 1시간 */
    public static Duration backoff(int attempts) {
        long minutes = Math.min(60, 1L << Math.min(6, Math.max(0, attempts - 1)));
        return Duration.ofMinutes(minutes);
    }

    private static List<Long> ids(List<Row> rows) {
        return rows.stream().map(Row::id).toList();
    }

    /** 보냈거나 포기한 지 7일 지난 행 (매일 04:30 KST) */
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void purge() {
        try {
            int n = outbox.purge();
            if (n > 0) log.info("보낼 표 정리: {}행", n);
        } catch (RuntimeException e) {
            log.warn("보낼 표 정리 실패: {}", e.toString());
        }
    }
}
