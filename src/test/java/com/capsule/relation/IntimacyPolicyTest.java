package com.capsule.relation;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.relation.service.IntimacyPolicy;
import org.junit.jupiter.api.Test;

/** 친밀도 인정 시간: 하루 한도 · 대화 없으면 절반 · 대화 보너스 (ADR 0058, api.md 22 '친밀도 규칙') */
class IntimacyPolicyTest {

    @Test
    void creditFollowsTheDailyCapAndTheChatBonus() {
        // 대화 없음: 절반. 대화 있고 호감도 안 오름: 그대로. 15점 오름: 1.5배. 7점: 1 + 7/15 × 0.5
        assertThat(IntimacyPolicy.credit(3000, 0, false, 0)).isEqualTo(1500);
        assertThat(IntimacyPolicy.credit(3000, 0, true, 0)).isEqualTo(3000);
        assertThat(IntimacyPolicy.credit(3000, 0, true, 15)).isEqualTo(4500);
        assertThat(IntimacyPolicy.credit(3000, 0, true, 7)).isEqualTo(3000 + 3000 * 7 / 30);
        // 내려간 점수는 깎지 않고, 15를 넘는 오름은 15로 본다
        assertThat(IntimacyPolicy.credit(3000, 0, true, -4)).isEqualTo(3000);
        assertThat(IntimacyPolicy.credit(3000, 0, true, 40)).isEqualTo(4500);
        // 보너스 뒤에도 그날 한도 7200(DB CHECK relation_daily.credited_seconds)을 넘지 않는다
        assertThat(IntimacyPolicy.credit(6000, 0, true, 15)).isEqualTo(7200);
        assertThat(IntimacyPolicy.credit(3000, 6000, true, 15)).isEqualTo(1200);
        assertThat(IntimacyPolicy.credit(3000, 7200, true, 15)).isZero();
        assertThat(IntimacyPolicy.credit(3000, 7200, false, 0)).isZero();
    }
}
