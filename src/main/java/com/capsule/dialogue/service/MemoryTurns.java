package com.capsule.dialogue.service;

import com.capsule.dialogue.api.DialogueEvents.MemorySkipped;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 기억 정리(답장 뒤 따로, ADR 0047)의 자리 · 차례 (ADR 0056).
 * 같은 사용자의 턴은 차례로: 연속 턴이 같이 돌면 둘 다 같은 사실을 ADD 했다. 차례 잠금은 Redis라 서버가 여러 대여도 지킨다.
 * 동시 실행 수는 서버마다 workers개. 자리가 없으면 slot-wait까지 기다리고, 그래도 없으면 이번 턴은 기억하지 않고 신호를 낸다
 * (전엔 세마포어 8개에 자리가 없으면 바로 말없이 건너뛰었다)
 */
@Component
public class MemoryTurns {

    private static final Logger log = LoggerFactory.getLogger(MemoryTurns.class);

    /** 차례 잠금 유효 시간: 기억 정리 마감(20초) + 자리 기다림보다 길게. 서버가 죽어도 이만큼 뒤 풀린다 */
    private static final Duration TURN_TTL = Duration.ofSeconds(60);

    private static final Duration TURN_POLL = Duration.ofMillis(100);

    private final Semaphore slots;
    private final Duration slotWait;
    private final StringRedisTemplate redis;
    private final ApplicationEventPublisher events;

    public MemoryTurns(
            @Value("${capsule.dialogue.memory-workers:32}") int workers,
            @Value("${capsule.dialogue.memory-slot-wait:10s}") Duration slotWait,
            StringRedisTemplate redis,
            ApplicationEventPublisher events) {
        this.slots = new Semaphore(workers);
        this.slotWait = slotWait;
        this.redis = redis;
        this.events = events;
    }

    /** 사용자 차례를 먼저 기다리고(자리를 잡은 채 기다리지 않게), 자리를 얻으면 work */
    public void run(long userId, Runnable work) {
        String key = "dialogue:memory-turn:" + userId;
        String token = UUID.randomUUID().toString();
        boolean locked = lock(key, token);
        try {
            if (!slots.tryAcquire(slotWait.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("기억 정리 자리를 {} 안에 못 얻어 이번 턴은 기억하지 않음 (사용자 {})", slotWait, userId);
                events.publishEvent(new MemorySkipped(userId));
                return;
            }
            try {
                work.run();
            } finally {
                slots.release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (locked) unlock(key, token);
        }
    }

    /** 앞 턴이 끝날 때까지(최대 TURN_TTL) 기다린다. Redis가 안 되면 차례 없이 돈다 (기억 하나 겹치는 게 답장 실패보다 낫다) */
    private boolean lock(String key, String token) {
        long until = System.nanoTime() + TURN_TTL.toNanos();
        try {
            while (System.nanoTime() < until) {
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, TURN_TTL))) return true;
                Thread.sleep(TURN_POLL);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("기억 정리 차례 잠금 실패, 차례 없이 진행: {}", e.toString());
        }
        return false;
    }

    // ponytail: 읽고 지우기 사이에 잠금이 만료돼 남이 잡으면 그걸 지운다 (TTL 60초 > 마감 20초라 사실상 없음). 문제 되면 Lua 비교 삭제
    private void unlock(String key, String token) {
        try {
            if (token.equals(redis.opsForValue().get(key))) redis.delete(key);
        } catch (RuntimeException e) {
            log.debug("기억 정리 차례 풀기 실패 (TTL로 풀림): {}", e.toString());
        }
    }
}
