package com.capsule.session.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.content.api.ContentTypes.MateInfo;
import com.capsule.content.api.ContentTypes.UnlockInfo;
import com.capsule.content.api.MateQuery;
import com.capsule.content.api.UnlockQuery;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.IntimacyNow;
import com.capsule.session.domain.MateConnection;
import com.capsule.session.dto.ConnectionListResponse;
import com.capsule.session.dto.MyMatesResponse;
import com.capsule.session.dto.RecordsResponse;
import com.capsule.session.repository.MateConnectionRepository;
import com.capsule.session.repository.MateTotals;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 내 메이트 (api.md 37) · 내 기록 (api.md 38) · 끝난 연결 목록 (api.md 54). 끝난 연결(connections)만 모은다 */
@Service
@RequiredArgsConstructor
public class RecordService {

    private static final int RECENT_SIZE = 5;
    private static final Set<String> RANGES = Set.of("DAY", "WEEK", "MONTH", "YEAR");

    /**
     * 짧은 연결 기준 (api.md 37 '짧은 연결', 2026-12-01 프론트 요청): 연결 시간이 이보다 짧으면 횟수 · 함께한 날 · 목록에서 뺀다.
     * 시간 합계에는 넣는다. 프론트는 60초 미만 연결을 목록에 보이지 않고 캡슐도 주지 않는다
     */
    public static final int COUNTED_MIN_SECONDS = 60;

    /** 54 목록 한 번에 받을 개수: 기본 · 최대 */
    private static final int PAGE_DEFAULT = 20;

    private static final int PAGE_MAX = 50;
    private static final Instant NO_LOWER = Instant.parse("1970-01-01T00:00:00Z");
    private static final Instant NO_UPPER = Instant.parse("9999-01-01T00:00:00Z");

    private final MateConnectionRepository sessions;
    private final MateQuery mates;
    private final UnlockQuery unlocks;
    private final RelationQuery relations;
    private final Clock clock;

    // ---- 37 내 메이트

    @Transactional(readOnly = true)
    public MyMatesResponse myMates(long userId) {
        List<MateTotals> totals = sessions.mateTotals(userId, COUNTED_MIN_SECONDS);
        if (totals.isEmpty()) {
            return new MyMatesResponse(List.of());
        }
        Set<Long> unlocked = relations.unlockedContentIds(userId);
        List<MyMatesResponse.MyMate> list = new ArrayList<>();
        for (MateTotals t : totals) {
            long mateId = t.getMateId();
            Optional<MateInfo> found = mates.find(mateId);
            if (found.isEmpty()) continue; // 캐릭터 행은 FK로 남아 있어 실제로는 없음
            MateInfo mate = found.get();
            list.add(new MyMatesResponse.MyMate(
                    mate.id(),
                    mate.name(),
                    mate.cardImageUrl(),
                    t.getFirstMetAt(),
                    t.getLastConnectedAt(),
                    t.getConnectionCount().intValue(),
                    t.getPresentSeconds().intValue(),
                    t.getConnectedSeconds().intValue(),
                    relationOf(mate, relations.intimacyNow(userId, mateId)),
                    unlocksOf(mate, unlocked),
                    sessions
                            .recentEnded(
                                    userId,
                                    mateId,
                                    COUNTED_MIN_SECONDS,
                                    org.springframework.data.domain.Limit.of(RECENT_SIZE))
                            .stream()
                            .map(s -> new MyMatesResponse.Recent(
                                    s.getId(),
                                    s.getStartedAt(),
                                    s.getEndedAt(),
                                    s.getPresentSeconds(),
                                    s.getConnectedSeconds()))
                            .toList()));
        }
        return new MyMatesResponse(list);
    }

    private static MyMatesResponse.Relation relationOf(MateInfo mate, IntimacyNow now) {
        boolean last = now.nextStageSeconds() == null;
        return new MyMatesResponse.Relation(
                now.stage(),
                SessionService.stageName(mate, now.stage()),
                last ? null : SessionService.stageName(mate, now.stage() + 1),
                now.nextStageSeconds(),
                now.stageProgress());
    }

    /** 이 메이트의 해금 콘텐츠 전부 (열리는 단계 순). 열렸는지는 relation의 해금 기록으로 */
    private List<MyMatesResponse.Unlock> unlocksOf(MateInfo mate, Set<Long> unlocked) {
        List<UnlockInfo> all = unlocks.between(mate.id(), 0, Integer.MAX_VALUE);
        return all.stream()
                .map(u -> new MyMatesResponse.Unlock(
                        u.id(),
                        u.type(),
                        u.title(),
                        u.unlockStage(),
                        SessionService.stageName(mate, u.unlockStage()),
                        u.expressionName(),
                        u.assetUrl(),
                        unlocked.contains(u.id())))
                .toList();
    }

    // ---- 38 내 기록

    /** range · date가 없거나 형식이 틀리면 400 INVALID_REQUEST */
    @Transactional(readOnly = true)
    public RecordsResponse records(long userId, String range, String date, Long mateId) {
        if (range == null || !RANGES.contains(range)) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        LocalDate base = date == null ? ConnectionDay.dayOf(Instant.now(clock)) : parseDate(date);
        LocalDate from;
        LocalDate to;
        switch (range) {
            case "DAY" -> {
                from = base;
                to = base;
            }
            case "WEEK" -> {
                from = base.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                to = from.plusDays(6);
            }
            case "MONTH" -> {
                from = base.withDayOfMonth(1);
                to = base.with(TemporalAdjusters.lastDayOfMonth());
            }
            default -> {
                from = base.withDayOfYear(1);
                to = base.with(TemporalAdjusters.lastDayOfYear());
            }
        }
        boolean byMonth = "YEAR".equals(range);
        List<MateConnection> list = sessions
                .endedStartedBetween(userId, ConnectionDay.startOf(from), ConnectionDay.startOf(to.plusDays(1)))
                .stream()
                .filter(s -> mateId == null || s.characterId() == mateId)
                .filter(s -> s.getConnectedSeconds() > 0) // 0초 연결은 이 화면에서 뺌 (2026-12-01 확정)
                .toList();

        // 빈 칸도 0으로: 기간의 칸을 먼저 다 만든다 (present · connected · count)
        Map<String, int[]> buckets = new LinkedHashMap<>();
        if (byMonth) {
            for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
                buckets.put(m.toString(), new int[3]);
            }
        } else {
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                buckets.put(d.toString(), new int[3]);
            }
        }
        Map<Long, int[]> byMate = new LinkedHashMap<>(); // present · connected · count
        Set<LocalDate> days = new HashSet<>();
        int present = 0;
        int connected = 0;
        int count = 0;
        for (MateConnection s : list) {
            LocalDate day = ConnectionDay.dayOf(s.getStartedAt());
            boolean counted = counted(s); // 짧은 연결은 시간 합계에만 (api.md 37 '짧은 연결')
            if (counted) days.add(day);
            int[] b = buckets.get(byMonth ? YearMonth.from(day).toString() : day.toString());
            b[0] += s.getPresentSeconds();
            b[1] += s.getConnectedSeconds();
            if (counted) b[2]++;
            int[] m = byMate.computeIfAbsent(s.characterId(), k -> new int[3]);
            m[0] += s.getPresentSeconds();
            m[1] += s.getConnectedSeconds();
            if (counted) m[2]++;
            present += s.getPresentSeconds();
            connected += s.getConnectedSeconds();
            if (counted) count++;
        }

        Map<Long, String> names = new HashMap<>();
        Function<Long, String> nameOf = id ->
                names.computeIfAbsent(id, k -> mates.find(k).map(MateInfo::name).orElse(null));
        List<RecordsResponse.MateSummary> mateList = byMate.entrySet().stream()
                .map(e -> new RecordsResponse.MateSummary(
                        e.getKey(),
                        nameOf.apply(e.getKey()),
                        e.getValue()[0],
                        e.getValue()[1],
                        e.getValue()[2],
                        relations.stage(userId, e.getKey())))
                // 함께한 시간이 많은 순 (명세에 순서가 없어 화면 기준으로 정함)
                .sorted(Comparator.comparingInt(RecordsResponse.MateSummary::presentSeconds)
                        .thenComparingInt(RecordsResponse.MateSummary::connectedSeconds)
                        .reversed()
                        .thenComparingLong(RecordsResponse.MateSummary::mateId))
                .toList();
        List<RecordsResponse.Recent> recent = list.stream()
                .filter(RecordService::counted) // 짧은 연결이 최근 5개 자리를 차지하지 않게
                .sorted(Comparator.comparing(MateConnection::getEndedAt)
                        .thenComparing(MateConnection::getId)
                        .reversed())
                .limit("DAY".equals(range) ? Long.MAX_VALUE : RECENT_SIZE) // DAY는 그날 연결 전부
                .map(s -> new RecordsResponse.Recent(
                        s.getId(),
                        s.characterId(),
                        nameOf.apply(s.characterId()),
                        s.getStartedAt(),
                        s.getEndedAt(),
                        s.getPresentSeconds(),
                        s.getConnectedSeconds()))
                .toList();
        return new RecordsResponse(
                from,
                to,
                present,
                connected,
                days.size(),
                count,
                buckets.entrySet().stream()
                        .map(e -> new RecordsResponse.Bucket(
                                e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]))
                        .toList(),
                mateList,
                recent);
    }

    // ---- 54 끝난 연결 목록

    /**
     * 조건은 모두 선택: mateId, date 또는 from · to(양끝 포함), cursor, size. 시작 시각 최신순 키셋 페이지.
     * date와 from · to를 같이 주거나, from > to, size 범위 밖, 잘못된 cursor는 400 INVALID_REQUEST
     */
    @Transactional(readOnly = true)
    public ConnectionListResponse connections(
            long userId, Long mateId, String date, String from, String to, String cursor, Integer size) {
        if (date != null && (from != null || to != null)) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        int pageSize = size == null ? PAGE_DEFAULT : size;
        if (pageSize < 1 || pageSize > PAGE_MAX) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        LocalDate fromDay = date != null ? parseDate(date) : from == null ? null : parseDate(from);
        LocalDate toDay = date != null ? fromDay : to == null ? null : parseDate(to);
        if (fromDay != null && toDay != null && fromDay.isAfter(toDay)) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        Cursor after = cursor == null ? new Cursor(NO_UPPER, Long.MAX_VALUE) : Cursor.decode(cursor);

        // 한 개 더 읽어서 다음 페이지가 있는지 본다
        List<MateConnection> page = sessions.endedPage(
                userId,
                COUNTED_MIN_SECONDS,
                mateId == null,
                mateId == null ? 0 : mateId,
                fromDay == null ? NO_LOWER : ConnectionDay.startOf(fromDay),
                toDay == null ? NO_UPPER : ConnectionDay.startOf(toDay.plusDays(1)),
                after.startedAt(),
                after.id(),
                org.springframework.data.domain.Limit.of(pageSize + 1));
        boolean more = page.size() > pageSize;
        List<MateConnection> shown = more ? page.subList(0, pageSize) : page;

        Map<Long, String> names = new HashMap<>();
        List<ConnectionListResponse.Item> items = shown.stream()
                .map(s -> new ConnectionListResponse.Item(
                        s.getId(),
                        s.characterId(),
                        names.computeIfAbsent(
                                s.characterId(),
                                k -> mates.find(k).map(MateInfo::name).orElse(null)),
                        s.getStartedAt(),
                        s.getEndedAt(),
                        s.getConnectedSeconds(),
                        s.getPresentSeconds()))
                .toList();
        MateConnection last = shown.isEmpty() ? null : shown.getLast();
        String next = more ? new Cursor(last.getStartedAt(), last.getId()).encode() : null;
        return new ConnectionListResponse(items, next);
    }

    /** 다음 페이지 자리: 마지막 항목의 (시작 시각, id). 화면에는 뜻 없는 문자열로 (base64url) */
    record Cursor(Instant startedAt, long id) {

        String encode() {
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString((startedAt + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String raw = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                int bar = raw.indexOf('|');
                if (bar < 0) throw new IllegalArgumentException("no separator");
                return new Cursor(Instant.parse(raw.substring(0, bar)), Long.parseLong(raw.substring(bar + 1)));
            } catch (IllegalArgumentException | DateTimeParseException e) { // NumberFormatException 포함
                throw new ApiException(CommonErrorCode.INVALID_REQUEST);
            }
        }
    }

    /** 횟수 · 함께한 날 · 목록에 넣는 연결 (짧은 연결 제외) */
    static boolean counted(MateConnection s) {
        return s.getConnectedSeconds() >= COUNTED_MIN_SECONDS;
    }

    private static LocalDate parseDate(String date) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
    }
}
