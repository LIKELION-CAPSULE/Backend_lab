package com.capsule.dialogue.adapter;

import com.capsule.dialogue.service.EpisodeService;
import com.capsule.session.api.ConnectionOpeningHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** session.api.ConnectionOpeningHandler 구현 (ADR 0041). 계약마다 얇은 클래스로 따로 둔다 (SessionClosingAdapter와 같은 이유) */
@Component
@RequiredArgsConstructor
public class ConnectionOpeningAdapter implements ConnectionOpeningHandler {

    private final EpisodeService episodes;

    @Override
    public Opening open(long connectionId, long userId, long mateId) {
        return episodes.open(connectionId, userId, mateId);
    }

    @Override
    public Opening fixed(long connectionId, long mateId) {
        return episodes.fixed(connectionId, mateId);
    }
}
