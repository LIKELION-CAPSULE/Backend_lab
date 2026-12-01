package com.capsule.user.adapter;

import com.capsule.user.api.UserQuery;
import com.capsule.user.api.UserTypes.UserProfile;
import com.capsule.user.service.ProfileService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * UserQuery 계약 구현. 계약마다 얇은 클래스로 따로 둔다:
 * 다른 모듈 테스트가 이 계약을 @MockitoBean으로 바꿔도 컨트롤러가 쓰는 ProfileService는 그대로 남게.
 */
@Component
@RequiredArgsConstructor
public class UserQueryAdapter implements UserQuery {

    private final ProfileService profiles;
    private final com.capsule.user.repository.UserRepository users;

    @Override
    public Optional<UserProfile> find(long userId) {
        return profiles.find(userId);
    }

    @Override
    public long activeUserCount() {
        return users.countByWithdrawnAtIsNull();
    }
}
