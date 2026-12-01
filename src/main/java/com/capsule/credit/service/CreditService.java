package com.capsule.credit.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.time.ClockConfig;
import com.capsule.credit.api.AttendanceGrantedEvent;
import com.capsule.credit.api.CreditCommands;
import com.capsule.credit.api.CreditQuery;
import com.capsule.credit.api.CreditTypes.Credits;
import com.capsule.credit.api.CreditTypes.SpendResult;
import com.capsule.credit.domain.CreditBusinessGrant;
import com.capsule.credit.domain.CreditErrorCode;
import com.capsule.credit.domain.CreditGrant;
import com.capsule.credit.domain.CreditLedgerEntry;
import com.capsule.credit.repository.CreditBusinessGrantRepository;
import com.capsule.credit.repository.CreditGrantRepository;
import com.capsule.credit.repository.CreditLedgerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 크레딧 (api.md 33 '크레딧 규칙', ADR 0031). 사용자마다 advisory lock으로 한 줄로 세운 뒤
 * ① 지난 출석분 소멸 ② 조회 · 차감 · 지급 순서로 처리한다 (배치 없음). 출석분은 버튼(53 checkIn)으로만 준다
 */
@Service
@Transactional
@RequiredArgsConstructor
public class CreditService implements CreditQuery, CreditCommands {

    /** 하루 출석 지급량 (PRD 확정값) */
    public static final int ATTENDANCE_AMOUNT = 1500;
    /** 출석 칸 수 (베타 12/1~14, api.md 52). 다 채우면 더 주지 않는다 */
    public static final int ATTENDANCE_DAYS = 14;
    /** 이 밑이면 low (SCR-34) */
    public static final int LOW_BELOW = 100;
    /**
     * 출석분이 사라지는 시각: 받은 다음 날 오전 5시(KST). 하루(출석 · 오늘 쓴 양)는 0시에 바뀐다 (api.md 16 · 33, 2026-12-01).
     * 그래서 0시 ~ 오전 5시에는 어제 출석분과 오늘 출석분이 같이 있을 수 있다
     */
    private static final LocalTime ATTENDANCE_EXPIRES_AT = LocalTime.of(5, 0);

    private final CreditGrantRepository grants;
    private final CreditLedgerRepository ledger;
    private final CreditBusinessGrantRepository businessGrants;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    @Override
    public Credits current(long userId) {
        Instant now = Instant.now(clock);
        return summary(refresh(userId, now), now);
    }

    @Override
    public int spentFor(long userId, UUID requestId) {
        return ledger.findByUserIdAndRequestId(userId, requestId)
                .map(e -> Math.max(0, -e.getChange()))
                .orElse(0);
    }

    @Override
    public SpendResult spend(long userId, int amount, String title, UUID requestId) {
        if (amount <= 0) throw new IllegalArgumentException("amount must be positive");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("title is required");
        if (requestId == null) throw new IllegalArgumentException("requestId is required");
        Instant now = Instant.now(clock);
        List<CreditGrant> open = refresh(userId, now);
        if (ledger.findByUserIdAndRequestId(userId, requestId).isPresent()) {
            return new SpendResult(true, summary(open, now)); // 같은 요청은 한 번만
        }
        if (balance(open, now) < amount) return new SpendResult(false, summary(open, now));
        int left = amount;
        for (CreditGrant g : open) { // 출석분(사라지는 것) 먼저
            if (left == 0) break;
            if (g.usable(now)) left -= g.use(left);
        }
        ledger.save(new CreditLedgerEntry(
                userId, CreditLedgerEntry.USE, title, -amount, balance(open, now), requestId, now));
        return new SpendResult(true, summary(open, now));
    }

    @Override
    public boolean grantInvite(long userId, int amount, long referralId, boolean inviter, String title) {
        if (amount <= 0) throw new IllegalArgumentException("amount must be positive");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("title is required");
        String source = CreditGrant.inviteSource(referralId, inviter);
        Instant now = Instant.now(clock);
        List<CreditGrant> open = refresh(userId, now);
        if (grants.existsByUserIdAndKindAndSource(userId, CreditGrant.INVITE, source)) return false;
        CreditGrant g = grants.save(CreditGrant.invite(userId, amount, source, now));
        open.add(g);
        ledger.save(
                new CreditLedgerEntry(userId, CreditLedgerEntry.INVITE, title, amount, balance(open, now), null, now));
        return true;
    }

    /**
     * 운영 지급 (ADR 0049, 관리용 API). 사라지지 않는 지급 건 + 내역 + 기록(credit_business_grants)을 한 트랜잭션으로.
     * 없는 사용자면 FK 위반(DataIntegrityViolationException)으로 전부 되돌린다
     */
    public Credits grantBusiness(long userId, int amount, String reason, String grantedBy) {
        Instant now = Instant.now(clock);
        List<CreditGrant> open = refresh(userId, now);
        CreditGrant g = grants.saveAndFlush(CreditGrant.business(userId, amount, now));
        open.add(g);
        businessGrants.save(new CreditBusinessGrant(userId, g.getId(), amount, reason, grantedBy, now));
        ledger.save(new CreditLedgerEntry(
                userId, CreditLedgerEntry.BUSINESS, BUSINESS_TITLE, amount, balance(open, now), null, now));
        return summary(open, now);
    }

    /** 34 운영 지급 내역 문구 (사용자에게 보임, reason은 운영 기록에만) */
    static final String BUSINESS_TITLE = "캡슐 지급";

    @Override
    public boolean refund(long userId, int amount, String title, String source) {
        if (amount <= 0) throw new IllegalArgumentException("amount must be positive");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("title is required");
        Instant now = Instant.now(clock);
        List<CreditGrant> open = refresh(userId, now); // 사용자 잠금 (같은 환불이 동시에 와도 한 번)
        if (grants.existsByUserIdAndKindAndSource(userId, CreditGrant.REFUND, source)) return false;
        CreditGrant g = grants.save(CreditGrant.refund(userId, amount, source, now));
        open.add(g);
        ledger.save(
                new CreditLedgerEntry(userId, CreditLedgerEntry.REFUND, title, amount, balance(open, now), null, now));
        return true;
    }

    /** 33: 요약 + 오늘 쓴 양 · 초대 보상 횟수 */
    public Summary summaryWithUsage(long userId) {
        Instant now = Instant.now(clock);
        return withUsage(userId, summary(refresh(userId, now), now), now);
    }

    public record Summary(Credits credits, int todayUsed, int invitedFriends) {}

    /** 52 출석 상태 */
    public Attendance attendance(long userId) {
        return attendance(userId, dayOf(Instant.now(clock)));
    }

    private Attendance attendance(long userId, LocalDate day) {
        boolean checked = grants.existsByUserIdAndKindAndGrantedOn(userId, CreditGrant.ATTENDANCE, day);
        return new Attendance(checked, (int) grants.countByUserIdAndKind(userId, CreditGrant.ATTENDANCE));
    }

    /** @param totalDays 출석한 날 수 (칸 수 = 14에서 멈춤) */
    public record Attendance(boolean checkedToday, int totalDays) {
        public int cycleDay() {
            return Math.min(totalDays, ATTENDANCE_DAYS);
        }
    }

    /** 53 오늘 출석하기. 잠근 뒤 확인하므로 연타 · 두 탭이어도 한 번만 (유니크 인덱스가 한 번 더 막음) */
    public CheckIn checkIn(long userId) {
        Instant now = Instant.now(clock);
        List<CreditGrant> open = refresh(userId, now);
        LocalDate day = dayOf(now); // 확인 · 저장 모두 같은 now (0시 직전에 잠금을 기다려도 같은 날)
        Attendance before = attendance(userId, day);
        if (before.checkedToday()) throw new ApiException(CreditErrorCode.ALREADY_CHECKED_IN);
        if (before.totalDays() >= ATTENDANCE_DAYS) throw new ApiException(CreditErrorCode.ATTENDANCE_COMPLETED);
        CreditGrant g = grants.save(CreditGrant.attendance(userId, ATTENDANCE_AMOUNT, day, attendanceExpiry(day), now));
        // 쓰는 순서(findOpen과 같게): 출석분끼리는 먼저 받은 것(= 먼저 사라지는 것) 먼저. 0시 ~ 오전 5시에는 어제 출석분이 앞에 남아 있다
        int firstNonAttendance = 0;
        while (firstNonAttendance < open.size()
                && CreditGrant.ATTENDANCE.equals(open.get(firstNonAttendance).getKind())) firstNonAttendance++;
        open.add(firstNonAttendance, g);
        ledger.save(new CreditLedgerEntry(
                userId, CreditLedgerEntry.ATTENDANCE, "출석", ATTENDANCE_AMOUNT, balance(open, now), null, now));
        // 알림(43 ATTENDANCE): user가 같은 트랜잭션에서 적는다 (ADR 0035)
        events.publishEvent(new AttendanceGrantedEvent(userId, ATTENDANCE_AMOUNT, day));
        int cycleDay = Math.min(before.totalDays() + 1, ATTENDANCE_DAYS);
        return new CheckIn(ATTENDANCE_AMOUNT, cycleDay, withUsage(userId, summary(open, now), now));
    }

    public record CheckIn(int granted, int cycleDay, Summary summary) {}

    // ---- 도우미

    private Summary withUsage(long userId, Credits credits, Instant now) {
        int used = ledger.usedSince(userId, dayStart(now));
        long invited = grants.countInviterRewards(userId);
        return new Summary(credits, used, (int) invited);
    }

    /** 잠그고, 지난 출석분 소멸. 소멸 전 지급 건(쓰는 순서)을 돌려준다 (출석분 지급은 checkIn만) */
    private List<CreditGrant> refresh(long userId, Instant now) {
        grants.lockUser(userId);
        List<CreditGrant> open = new java.util.ArrayList<>(grants.findOpen(userId));
        // ① 소멸: 남은 양을 내역에 −로 남기고 표시 (0이면 표시만)
        for (CreditGrant g : List.copyOf(open)) {
            if (g.usable(now)) continue;
            open.remove(g);
            g.expire(now);
            if (g.getRemaining() > 0) {
                ledger.save(new CreditLedgerEntry(
                        userId, CreditLedgerEntry.EXPIRE, "출석분 소멸", -g.getRemaining(), balance(open, now), null, now));
            }
        }
        return open;
    }

    private static int balance(List<CreditGrant> open, Instant now) {
        return open.stream()
                .filter(g -> g.usable(now))
                .mapToInt(CreditGrant::getRemaining)
                .sum();
    }

    private Credits summary(List<CreditGrant> open, Instant now) {
        int attendance = open.stream()
                .filter(g -> g.usable(now) && CreditGrant.ATTENDANCE.equals(g.getKind()))
                .mapToInt(CreditGrant::getRemaining)
                .sum();
        int invite = open.stream()
                .filter(g -> g.usable(now) && CreditGrant.INVITE.equals(g.getKind()))
                .mapToInt(CreditGrant::getRemaining)
                .sum();
        int business = open.stream()
                .filter(g -> g.usable(now) && CreditGrant.BUSINESS.equals(g.getKind()))
                .mapToInt(CreditGrant::getRemaining)
                .sum();
        int total = balance(open, now); // 환불분(REFUND)도 포함: 종류별 칸에는 없지만 쓸 수 있는 크레딧
        // 이 요청의 refresh가 방금 만든 출석 건은 createdAt이 같은 now (SCR-39 출석 토스트)
        boolean grantedNow =
                open.stream().anyMatch(g -> CreditGrant.ATTENDANCE.equals(g.getKind()) && now.equals(g.getCreatedAt()));
        // 0시 ~ 오전 5시에는 어제 · 오늘 출석분이 같이 있을 수 있다: 남은 것 중 가장 먼저 사라지는 시각.
        // 남은 출석분이 없으면 지금 받으면 사라질 시각 (api.md 33 attendanceExpiresAt)
        Instant attendanceExpiresAt = open.stream()
                .filter(g -> g.usable(now) && CreditGrant.ATTENDANCE.equals(g.getKind()) && g.getRemaining() > 0)
                .map(CreditGrant::getExpiresAt)
                .min(Comparator.naturalOrder())
                .orElse(attendanceExpiry(dayOf(now)));
        return new Credits(
                total, attendance, attendanceExpiresAt, invite, total < LOW_BELOW, total == 0, grantedNow, business);
    }

    /** 하루는 0시(KST)에 바뀐다 (api.md 16 '하루 기준') */
    public static LocalDate dayOf(Instant at) {
        return at.atZone(ClockConfig.KST).toLocalDate();
    }

    private static Instant dayStart(Instant now) {
        return dayOf(now).atStartOfDay(ClockConfig.KST).toInstant();
    }

    /** day에 받은 출석분이 사라지는 시각 = 다음 날 오전 5시 KST (api.md 33 '크레딧 규칙') */
    public static Instant attendanceExpiry(LocalDate day) {
        return day.plusDays(1)
                .atTime(ATTENDANCE_EXPIRES_AT)
                .atZone(ClockConfig.KST)
                .toInstant();
    }
}
