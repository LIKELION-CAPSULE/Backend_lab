package com.capsule.user.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.ratelimit.RateLimiter;
import com.capsule.credit.api.CreditCommands;
import com.capsule.user.api.UserSignedUpEvent;
import com.capsule.user.client.EmailSender;
import com.capsule.user.client.KakaoClient;
import com.capsule.user.domain.Age;
import com.capsule.user.domain.User;
import com.capsule.user.domain.UserErrorCode;
import com.capsule.user.dto.KakaoProfile;
import com.capsule.user.dto.KakaoRequest;
import com.capsule.user.dto.KakaoSignupRequest;
import com.capsule.user.dto.Login;
import com.capsule.user.dto.SignupRequest;
import com.capsule.user.dto.TermVersion;
import com.capsule.user.repository.AlertRequestRepository;
import com.capsule.user.repository.TermsRepository;
import com.capsule.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 약관, 이메일 인증, 가입, 로그인, 카카오 (api.md 1~6). 토큰 발급은 {@link TokenService}. */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Duration CODE_TTL = Duration.ofMinutes(5);
    private static final Duration VERIFICATION_TTL = Duration.ofMinutes(10);
    private static final int MAX_FAILURES = 5;
    /** 번호를 새로 받아도 이어지는 이메일별 틀린 횟수 (api.md 3, 2026-12-01 보안 리뷰): 24시간 15번 */
    private static final int DAILY_CODE_FAILURES = 15;

    private static final Duration DAY = Duration.ofHours(24);
    private static final int PASSWORD_MIN = 8;
    private static final int BCRYPT_MAX_BYTES = 72; // 넘으면 BCryptPasswordEncoder가 예외를 던진다
    private static final String KAKAO = "KAKAO";
    private static final SecureRandom RANDOM = new SecureRandom();
    /** 출시 알림(45)을 신청한 이메일로 가입하면 주는 운영 지급분 (PM 12/4). 카카오 가입은 이메일을 받지 않아 해당 없음 */
    private static final int WAITLIST_BONUS = 1500;

    private final UserRepository users;
    private final TermsRepository terms;
    private final StringRedisTemplate redis;
    private final RateLimiter rateLimiter;
    private final PasswordEncoder passwordEncoder;
    private final EmailSender emailSender;
    private final KakaoClient kakaoClient;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SignupPolicy signupPolicy;
    private final LoginGuard loginGuard;
    private final MailLimits mailLimits;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final AlertRequestRepository waitlist;
    private final CreditCommands credits;

    /** 없는 이메일 · 비밀번호 없는 계정도 비밀번호 비교 시간을 쓰게 (응답 시간으로 가입 여부를 알 수 없게, api.md 5) */
    private volatile String dummyHash;

    @Transactional(readOnly = true)
    public List<TermVersion> terms() {
        return terms.latestVersions(Instant.now(clock));
    }

    /** 6자리 번호를 5분 보관하고 메일로 보낸다. 돌려주는 값 = 유효 시간(초). address = 요청 제한용 접속 주소 */
    public int requestVerification(String rawEmail, String address) {
        String email = normalize(rawEmail);
        if (!isEmail(email)) {
            throw new ApiException(UserErrorCode.INVALID_EMAIL);
        }
        mailLimits.address(address); // 409(가입 여부) 판정보다 먼저: 가입 여부 대량 조회도 같이 센다
        if (users.existsByEmail(email)) {
            throw new ApiException(UserErrorCode.EMAIL_ALREADY_USED);
        }
        if (codeBlocked(email)) {
            throw new ApiException(CommonErrorCode.TOO_MANY_REQUESTS); // 24시간 안에 15번 틀림 (api.md 2)
        }
        String rateKey = mailLimits.verification(email);
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        redis.opsForValue().set(codeKey(email), code, CODE_TTL);
        redis.delete(codeFailKey(email));
        try {
            emailSender.sendVerificationCode(email, code);
        } catch (RuntimeException e) {
            // 메일이 안 나갔는데 1분 동안 429가 나지 않게, 보내지 못한 번호와 제한을 지우고 500으로 넘긴다
            redis.delete(codeKey(email));
            mailLimits.releaseMinute(rateKey);
            throw e;
        }
        return (int) CODE_TTL.toSeconds();
    }

    /**
     * 맞으면 가입 토큰(10분, 값은 이메일). 한 번호를 5번째로 틀리면 번호를 버린다.
     * 같은 이메일로 24시간 안에 15번 틀리면 번호를 버리고 그 24시간 동안 확인 · 새 번호 요청을 막는다 (api.md 3)
     */
    public String confirmVerification(String rawEmail, String code) {
        String email = normalize(rawEmail);
        if (codeBlocked(email)) {
            redis.delete(List.of(codeKey(email), codeFailKey(email)));
            throw new ApiException(UserErrorCode.TOO_MANY_ATTEMPTS);
        }
        String saved = redis.opsForValue().get(codeKey(email));
        if (saved == null) {
            throw new ApiException(UserErrorCode.CODE_EXPIRED);
        }
        if (!saved.equals(code)) {
            if (!rateLimiter.tryAcquire(dailyCodeFailKey(email), DAILY_CODE_FAILURES - 1, DAY)
                    || !rateLimiter.tryAcquire(codeFailKey(email), MAX_FAILURES - 1, CODE_TTL)) {
                redis.delete(List.of(codeKey(email), codeFailKey(email)));
                throw new ApiException(UserErrorCode.TOO_MANY_ATTEMPTS);
            }
            // 남은 시도 횟수 (api.md 3, SCR-51 '(2/5)'): 틀린 횟수는 방금 올린 값. 24시간 한도가 더 적게 남았으면 그쪽
            int remaining = Math.min(
                    MAX_FAILURES - count(codeFailKey(email)), DAILY_CODE_FAILURES - count(dailyCodeFailKey(email)));
            throw new ApiException(UserErrorCode.INVALID_CODE, Map.of("remainingAttempts", remaining));
        }
        redis.delete(List.of(codeKey(email), codeFailKey(email)));
        String token = "vt_" + TokenService.randomToken();
        redis.opsForValue().set(verifiedKey(token), email, VERIFICATION_TTL);
        return token;
    }

    @Transactional
    public Login signup(SignupRequest req) {
        String verifiedKey = req.verificationToken() == null ? null : verifiedKey(req.verificationToken());
        String email = verifiedKey == null ? null : redis.opsForValue().get(verifiedKey);
        if (email == null) {
            throw new ApiException(UserErrorCode.VERIFICATION_EXPIRED);
        }
        String password = req.password();
        requireValidPassword(password);
        String nickname = User.validNickname(req.nickname());
        LocalDate birthDate = Age.validBirthDate(req.birthDate(), Age.today(clock));
        String deviceHash = SignupPolicy.validDeviceHash(req.deviceHash());
        Instant now = Instant.now(clock);
        List<Long> agreed = agreedLatestTerms(req.agreedTermVersionIds(), now);
        if (users.existsByEmail(email)) {
            throw new ApiException(UserErrorCode.EMAIL_ALREADY_USED);
        }
        signupPolicy.requireSeat();
        User user;
        try {
            // 가입 버튼 연타처럼 같은 이메일이 동시에 오면 둘 다 위 확인을 지나고, 늦은 쪽은 users.email UNIQUE에 막힌다.
            // flush로 여기서 바로 부딪히게 해 500 대신 409로 (api.md 4, #40)
            user = users.saveAndFlush(User.emailUser(
                    email, passwordEncoder.encode(password), nickname, birthDate, signupPolicy.newReferralCode(), now));
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(UserErrorCode.EMAIL_ALREADY_USED);
        }
        terms.recordAgreements(user.getId(), agreed);
        users.insertSignupDevice(deviceHash, user.getId());
        if (waitlist.claimWaitlist(email) > 0) {
            credits.grantBusiness(user.getId(), WAITLIST_BONUS, "사전신청 이메일로 가입", "자동");
        }
        redis.delete(verifiedKey);
        events.publishEvent(new UserSignedUpEvent(user.getId(), "EMAIL", now)); // 운영 신호 (ADR 0056)
        return new Login(user.getId(), true, true);
    }

    /**
     * 없는 이메일·틀린 비밀번호·탈퇴는 구분하지 않는다(응답도 시간도). 잠금 · 요청 제한은 {@link LoginGuard} (api.md 5).
     * address = 요청 제한용 접속 주소
     */
    @Transactional
    public Login login(String rawEmail, String password, String address) {
        String email = normalize(rawEmail);
        loginGuard.beforeAttempt(email, address);
        Optional<User> found = users.findByEmail(email).filter(User::isActive);
        String hash = found.map(User::passwordHash).orElse(null);
        boolean comparable = password != null && password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
        // 계정이 없어도 같은 비교를 한 번 한다: 있는 계정만 bcrypt 시간이 걸리면 응답 시간으로 가입 여부가 드러남
        boolean matches = comparable && passwordEncoder.matches(password, hash != null ? hash : dummyHash());
        if (hash == null || !matches) {
            throw loginGuard.failed(email, address);
        }
        loginGuard.succeeded(email, address);
        User user = found.get();
        user.loggedIn(Instant.now(clock));
        return new Login(user.getId(), user.onboardingRequired(), false);
    }

    private String dummyHash() {
        String h = dummyHash;
        if (h == null) {
            h = passwordEncoder.encode(TokenService.randomToken());
            dummyHash = h;
        }
        return h;
    }

    /** 이메일 인증번호를 24시간 안에 15번 틀림 (api.md 2 · 3) */
    private boolean codeBlocked(String email) {
        return count(dailyCodeFailKey(email)) >= DAILY_CODE_FAILURES;
    }

    /** 횟수 키 값 (없으면 0) */
    private int count(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? 0 : Integer.parseInt(value);
    }

    /** 카카오 가입 토큰 (api.md 6 · 49, 2026-11-26): 10분, 1회용. 카카오 회원번호 · 닉네임은 Redis에만 */
    public static final Duration KAKAO_SIGNUP_TTL = Duration.ofMinutes(10);

    private static final String KAKAO_SIGNUP_PREFIX = "kst_";

    /**
     * 6: 이미 가입했으면 로그인. 처음이면 계정을 만들지 않고 정원 확인 뒤 가입 토큰을 맡겨 403 KAKAO_SIGNUP_REQUIRED
     * (약관 동의를 받은 뒤 49로 가입). 카카오 호출(네트워크 왕복 2번)은 트랜잭션 밖에서 한다. 카카오가 느려도 DB 커넥션을 붙잡지 않게
     */
    public Login kakao(KakaoRequest req) {
        // 인가 코드는 한 번만 쓸 수 있어서, 요청 모양 검사를 카카오 호출보다 먼저 한다
        SignupPolicy.validDeviceHash(req.deviceHash());
        KakaoProfile profile = kakaoClient
                .fetchProfile(req.code(), req.redirectUri())
                .orElseThrow(() -> new ApiException(UserErrorCode.SOCIAL_AUTH_FAILED));
        Login existing = tx.execute(status -> loginKakaoUser(profile).orElse(null));
        if (existing != null) return existing;
        signupPolicy.requireSeat(); // 정원이 찼으면 동의 화면까지 가지 않게 여기서 (49에서 한 번 더)
        String token = KAKAO_SIGNUP_PREFIX + TokenService.randomToken();
        redis.opsForValue().set(kakaoSignupKey(token), stash(profile), KAKAO_SIGNUP_TTL);
        throw new ApiException(
                UserErrorCode.KAKAO_SIGNUP_REQUIRED,
                Map.of("signupToken", token, "expiresInSeconds", KAKAO_SIGNUP_TTL.toSeconds()));
    }

    /**
     * 49 카카오 가입 완료: 약관 · 정원을 먼저 확인하고(틀리면 토큰이 살아 있어 다시 보낼 수 있음) 토큰을 꺼내면서 지운 뒤
     * users + user_social_accounts + user_terms + signup_devices를 한 트랜잭션으로
     */
    public Login kakaoSignup(KakaoSignupRequest req) {
        String deviceHash = SignupPolicy.validDeviceHash(req.deviceHash());
        String token = req.signupToken();
        if (token == null || !token.startsWith(KAKAO_SIGNUP_PREFIX) || token.length() > 100) {
            throw new ApiException(UserErrorCode.SIGNUP_TOKEN_INVALID);
        }
        Instant now = Instant.now(clock);
        List<Long> agreed = tx.execute(status -> agreedLatestTerms(req.agreedTermVersionIds(), now));
        signupPolicy.requireSeat();
        String saved = redis.opsForValue().getAndDelete(kakaoSignupKey(token)); // 1회용: 동시에 와도 한 번만
        if (saved == null) throw new ApiException(UserErrorCode.SIGNUP_TOKEN_EXPIRED);
        KakaoProfile profile = unstash(saved);
        try {
            return createKakaoUser(profile, deviceHash, agreed, now);
        } catch (DataIntegrityViolationException e) {
            // 같은 카카오 회원이 토큰 두 개로 동시에 가입: 늦은 쪽은 (KAKAO, 회원번호) 충돌 → 먼저 생긴 계정으로 로그인
            return tx.execute(status -> loginKakaoUser(profile))
                    .orElseThrow(() -> new ApiException(UserErrorCode.SOCIAL_AUTH_FAILED));
        }
    }

    private Login createKakaoUser(KakaoProfile profile, String deviceHash, List<Long> agreed, Instant now) {
        return tx.execute(status -> loginKakaoUser(profile).orElseGet(() -> {
            String nickname = User.fitNickname(profile.nickname());
            if (nickname.isEmpty()) {
                // 닉네임 동의는 필수 항목(api.md 6)이지만 비어 올 수 있어 NOT NULL을 지키려고 둔 기본값. 프로필 설정에서 바꿀 수 있다
                nickname = "카카오 사용자";
            }
            signupPolicy.requireSeat();
            User user = users.save(User.socialUser(nickname, signupPolicy.newReferralCode(), now));
            users.insertSocialAccount(KAKAO, profile.providerUserId(), user.getId());
            users.insertSignupDevice(deviceHash, user.getId());
            terms.recordAgreements(user.getId(), agreed);
            events.publishEvent(new UserSignedUpEvent(user.getId(), "KAKAO", now)); // 운영 신호 (ADR 0056)
            return new Login(user.getId(), true, true);
        }));
    }

    /** 이미 가입한 카카오 사용자면 로그인 (탈퇴한 계정은 401) */
    private Optional<Login> loginKakaoUser(KakaoProfile profile) {
        Optional<Long> existingId = users.findUserIdBySocialAccount(KAKAO, profile.providerUserId());
        if (existingId.isEmpty()) return Optional.empty();
        User user = users.findById(existingId.get())
                .filter(User::isActive)
                .orElseThrow(() -> new ApiException(UserErrorCode.SOCIAL_AUTH_FAILED));
        user.loggedIn(Instant.now(clock));
        return Optional.of(new Login(user.getId(), user.onboardingRequired(), false));
    }

    private static String kakaoSignupKey(String token) {
        return "auth:kakao-signup:" + token;
    }

    /** 회원번호 + 줄바꿈 + 닉네임 (회원번호는 숫자라 줄바꿈이 없음) */
    private static String stash(KakaoProfile p) {
        return p.providerUserId() + "\n" + (p.nickname() == null ? "" : p.nickname());
    }

    private static KakaoProfile unstash(String s) {
        int i = s.indexOf('\n');
        return i < 0 ? new KakaoProfile(s, "") : new KakaoProfile(s.substring(0, i), s.substring(i + 1));
    }

    /** 필수 약관마다 최신 시행 버전에 동의했는지 본다. 기록할 id = 보낸 것 중 지금 최신 버전인 것 */
    private List<Long> agreedLatestTerms(List<Long> agreedIds, Instant now) {
        Set<Long> agreed = agreedIds == null ? Set.of() : new HashSet<>(agreedIds);
        List<TermVersion> latest = terms.latestVersions(now);
        // 필수 약관이 하나도 없으면(약관 데이터를 아직 안 넣은 DB) 동의 없이 가입되지 않게 막는다
        if (latest.stream().noneMatch(TermVersion::required)
                || latest.stream().anyMatch(t -> t.required() && !agreed.contains(t.termVersionId()))) {
            throw new ApiException(UserErrorCode.TERMS_REQUIRED);
        }
        return latest.stream()
                .map(TermVersion::termVersionId)
                .filter(agreed::contains)
                .toList();
    }

    /** 가입 · 비밀번호 재설정 공통: 8자 이상, 72바이트 이하(bcrypt 한계) */
    public static void requireValidPassword(String password) {
        if (password == null
                || password.length() < PASSWORD_MIN
                || password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ApiException(UserErrorCode.INVALID_PASSWORD);
        }
    }

    public static String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    public static boolean isEmail(String normalizedEmail) {
        return EMAIL.matcher(normalizedEmail).matches();
    }

    private static String dailyCodeFailKey(String email) {
        return "auth:email-code-fail-day:" + email;
    }

    private static String codeKey(String email) {
        return "auth:email-code:" + email;
    }

    private static String codeFailKey(String email) {
        return "auth:email-code-fail:" + email;
    }

    private static String verifiedKey(String token) {
        return "auth:verified:" + token;
    }
}
