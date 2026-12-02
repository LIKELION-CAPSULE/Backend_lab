package com.capsule.relation.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.domain.Relation;
import com.capsule.relation.domain.RelationLog;
import com.capsule.relation.dto.RelationLabView;
import com.capsule.relation.dto.RelationLabView.LogLine;
import com.capsule.relation.repository.RelationLogRepository;
import com.capsule.relation.repository.RelationRepository;
import com.capsule.user.api.UserQuery;
import com.capsule.user.api.UserTypes.UserProfile;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 실험실 '테스트 계정' 탭 (실험실이 켜졌을 때만, 서버에서는 관리자 로그인 뒤): 실제 계정의 호감도 · 친밀도 단계를 손으로 맞추고
 * 변화 기록을 본다. 에피소드 해금 · 호감도 표시를 며칠 기다리지 않고 바로 보려는 것.
 */
@Service
@ConditionalOnProperty(name = "capsule.llm.lab.enabled", havingValue = "true")
@Transactional
@RequiredArgsConstructor
public class RelationLab {

    private final RelationRepository relations;
    private final RelationLogRepository logs;
    private final RelationQuery query;
    private final Clock clock;
    private final EntityManager entityManager;
    private final UserQuery users;

    @Transactional(readOnly = true)
    public RelationLabView view(long userId, long characterId) {
        List<LogLine> lines = relations
                .findByUserIdAndCharacterId(userId, characterId)
                .map(r -> logs.findTop30ByRelationIdOrderByIdDesc(r.getId()).stream()
                        .map(l -> new LogLine(
                                l.getReason(), l.getSignal(), l.getDelta(), l.getSessionId(), l.getCreatedAt()))
                        .toList())
                .orElse(List.of());
        return new RelationLabView(query.view(userId, characterId), query.stage(userId, characterId), lines);
    }

    /** 테스트 계정 탭: 최근 연결을 시작한 관계 20개 (운영자가 앱에서 연결한 뒤 userId를 몰라도 고르게) */
    @Transactional(readOnly = true)
    public List<RelationLabView.Recent> recent() {
        return relations.findTop20ByOrderByLastMetAtDesc().stream()
                .map(r -> new RelationLabView.Recent(
                        r.getUserId(),
                        users.find(r.getUserId()).map(UserProfile::nickname).orElse(null),
                        r.getCharacterId(),
                        r.getStage(),
                        r.getLastMetAt()))
                .toList();
    }

    /**
     * null이 아닌 것만 맞춘다.
     * 점수는 맞춘 만큼을 ADJUST로 기록에 남겨 "50 + 기록의 합 = 지금 점수"를 지킨다. 연결 id(connection_id)는 비어도 된다.
     * sessionId는 검증하지 않는다(session 모듈 테이블).
     * 친밀도 단계(에피소드 해금 기준)는 누적 인정 시간을 그 단계 시작값으로 맞춘다. 정산 기록이 없어 50의 그 단계 unlockedAt은 null
     */
    public RelationLabView adjust(
            long userId, long characterId, Integer points, Long sessionId, Integer intimacyStage) {
        if (intimacyStage != null && (intimacyStage < 1 || intimacyStage > IntimacyPolicy.MAX_STAGE)) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        Instant now = Instant.now(clock);
        relations.insertIfAbsent(userId, characterId, now);
        Relation rel = relations.findLockedByUserIdAndCharacterId(userId, characterId);
        if (points != null) {
            int delta = AffinityPolicy.clamp(points) - rel.points();
            if (delta != 0) {
                logs.save(new RelationLog(rel.getId(), "ADJUST", delta, sessionId, null, null, null, now));
                relations.addPoints(rel.getId(), delta);
            }
        }
        if (intimacyStage != null) {
            relations.setIntimacy(rel.getId(), IntimacyPolicy.stageStart(intimacyStage), intimacyStage);
        }
        entityManager.refresh(rel); // 벌크 갱신은 컨텍스트에 안 보이므로 이 행만 다시 읽는다 (RelationService와 같음)
        return view(userId, characterId);
    }
}
