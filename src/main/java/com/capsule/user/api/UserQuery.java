package com.capsule.user.api;

import com.capsule.user.api.UserTypes.UserProfile;
import java.util.Optional;

public interface UserQuery {

    /** 탈퇴한 사용자는 빈 값 */
    Optional<UserProfile> find(long userId);

    /** 탈퇴하지 않은 가입자 수 (베타 정원과 같은 기준, 명세 4 · 6). 운영 알림(analytics.md 베타 정원)이 쓴다 */
    long activeUserCount();
}
