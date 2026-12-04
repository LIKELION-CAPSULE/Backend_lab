package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.dialogue.domain.CharacterMemory;
import com.capsule.dialogue.dto.ChatInput.Note;
import com.capsule.dialogue.repository.CharacterMemoryRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 기억 후보: 오래된 하다 만 이야기는 첫 대화에 다시 묻지 않는다 (B11), 자음뿐인 말은 기억 정리를 안 부른다 (B12). DB · LLM 없음 */
class MemoryKeeperTest {

    static final Instant NOW = Instant.parse("2026-11-30T03:00:00Z");

    static CharacterMemory memory(String kind, String content, Instant updatedAt) {
        return new CharacterMemory(1, 2, content, UUID.randomUUID(), updatedAt).tagged(kind, "면접", 3);
    }

    @Test
    void staleThreadsAreOnlyRecalledByKeyword() {
        CharacterMemoryRepository repo = mock(CharacterMemoryRepository.class);
        when(repo.findByUserIdAndCharacterIdOrderById(1, 2))
                .thenReturn(List.of(
                        memory(CharacterMemory.THREAD, "사용자는 다음 주 면접", NOW.minus(Duration.ofDays(3))),
                        memory(CharacterMemory.THREAD, "사용자는 지난달 면접 봄", NOW.minus(Duration.ofDays(8))),
                        memory(CharacterMemory.PROFILE, "사용자는 디자이너", NOW.minus(Duration.ofDays(30)))));
        MemoryKeeper keeper = new MemoryKeeper(
                null, null, repo, null, RuntimeSettings.fixed(YmlDefaults.DIALOGUE), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(keeper.notes(1, 2))
                .extracting(Note::kind)
                .containsExactly(CharacterMemory.THREAD, CharacterMemory.EVENT, CharacterMemory.PROFILE);
    }

    @Test
    void memoriesSayHowFarTheirDateIsFromToday() {
        // 답장 카드에는 오늘 날짜를 넣지 않아서(E-8) 기억의 날짜 뒤에 오늘과의 거리를 붙인다 (ADR 0047)
        java.time.LocalDate today = java.time.LocalDate.of(2026, 11, 30);
        assertThat(MemoryKeeper.dated("사용자는 11/30 면접 봄", today)).isEqualTo("사용자는 11/30(오늘) 면접 봄");
        assertThat(MemoryKeeper.dated("사용자는 12/1 발표", today)).isEqualTo("사용자는 12/1(내일) 발표");
        assertThat(MemoryKeeper.dated("사용자는 12/10 여행 감", today)).isEqualTo("사용자는 12/10(10일 뒤) 여행 감");
        assertThat(MemoryKeeper.dated("사용자는 11/28 시험 봄", today)).isEqualTo("사용자는 11/28(2일 전) 시험 봄");
        assertThat(MemoryKeeper.dated("사용자는 디자이너", today)).isEqualTo("사용자는 디자이너");
        assertThat(MemoryKeeper.dated("사용자는 1/3 개강", today)).isEqualTo("사용자는 1/3(34일 뒤) 개강"); // 12월의 1월은 내년
        assertThat(MemoryKeeper.dated("사용자는 12/25 여행", java.time.LocalDate.of(2027, 1, 10)))
                .isEqualTo("사용자는 12/25(16일 전) 여행"); // 1월의 12월은 지난해
        assertThat(MemoryKeeper.dated("사용자는 2/30에 뭔가", today)).isEqualTo("사용자는 2/30에 뭔가"); // 없는 날짜는 그대로
        assertThat(MemoryKeeper.dated("사용자는 콩이 3/4 사이즈 옷", today))
                .isEqualTo("사용자는 콩이 3/4(94일 뒤) 사이즈 옷"); // 분수는 못 가린다 (드묾. 반년 넘게 지난 날짜는 내년으로 본다)
    }

    @Test
    void memoriesWithoutADateSayWhenTheyWereLearned() {
        // 날짜 없이 들어간 기억을 모델이 방금 일처럼 썼다 (12/4): EVENT · THREAD는 알게 된 때를 사람 말로, PROFILE · 날짜 있는 글은 그대로
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofHours(1)), NOW)).isEqualTo("아까");
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofHours(5)), NOW)).isEqualTo("오늘"); // 한국 시간 같은 날 (07시 → 12시)
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofDays(1)), NOW)).isEqualTo("어제");
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofDays(4)), NOW)).isEqualTo("며칠 전");
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofDays(9)), NOW)).isEqualTo("지난주");
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofDays(20)), NOW)).isEqualTo("몇 주 전");
        assertThat(MemoryKeeper.ago(NOW.minus(Duration.ofDays(60)), NOW)).isEqualTo("한참 전");

        CharacterMemoryRepository repo = mock(CharacterMemoryRepository.class);
        when(repo.findByUserIdAndCharacterIdOrderById(1, 2))
                .thenReturn(List.of(
                        memory(CharacterMemory.EVENT, "사용자는 카페 면접 봄", NOW.minus(Duration.ofDays(9))),
                        memory(CharacterMemory.THREAD, "사용자는 면접 결과 기다림", NOW.minus(Duration.ofDays(2))),
                        memory(CharacterMemory.EVENT, "사용자는 11/28 시험 봄", NOW.minus(Duration.ofDays(9))),
                        memory(CharacterMemory.PROFILE, "사용자는 디자이너", NOW.minus(Duration.ofDays(30))),
                        // 옛 회고 행은 카드에 넣지 않는다 (회고를 뺐다)
                        memory(CharacterMemory.PROFILE, "사용자는 장난스럽게 호감을 드러낸다", NOW)
                                .tagged(CharacterMemory.PROFILE, MemoryKeeper.REFLECTION, 3)));
        MemoryKeeper keeper = new MemoryKeeper(
                null, null, repo, null, RuntimeSettings.fixed(YmlDefaults.DIALOGUE), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(keeper.notes(1, 2))
                .extracting(Note::content, Note::when)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("사용자는 카페 면접 봄", "지난주"),
                        org.assertj.core.groups.Tuple.tuple("사용자는 면접 결과 기다림", "며칠 전"),
                        org.assertj.core.groups.Tuple.tuple("사용자는 11/28(2일 전) 시험 봄", null),
                        org.assertj.core.groups.Tuple.tuple("사용자는 디자이너", null));
    }

    @Test
    void multiLineMemoryIsRejected() {
        // 모델의 생각이 기억 글로 저장된 적이 있다 ("… 정도다.\n\n사용")
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> MemoryKeeper.written("{\"kind\":\"PROFILE\",\"content\":\"기억할 사실은 제품 강도 정도다.\\n\\n사용\"}"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void overflowDropsTheLeastWorthNonProfileMemory() {
        // 결정 모델이 못 고르면 PROFILE(이름 · 하는 일)은 두고 importance 최저 · 오래된 것 (전엔 가장 오래된 것 = 첫날 PROFILE)
        CharacterMemory profile = memory(CharacterMemory.PROFILE, "사용자는 디자이너", NOW);
        CharacterMemory old = memory(CharacterMemory.EVENT, "사용자는 떡볶이 먹음", NOW).tagged(CharacterMemory.EVENT, "", 1);
        CharacterMemory big = memory(CharacterMemory.THREAD, "사용자는 면접", NOW).tagged(CharacterMemory.THREAD, "면접", 3);
        assertThat(MemoryKeeper.leastWorth(List.of(profile, old, big))).isSameAs(old);
        assertThat(MemoryKeeper.leastWorth(List.of(profile))).isSameAs(profile); // 전부 PROFILE이면 그중에서
    }

    @Test
    void lowConfidenceEditsAndDeletesAreIgnored() {
        // 고치기 · 지우기는 확신이 문턱(signal-min-confidence) 이상일 때만: 보기 40개 중 낮은 확신으로 엉뚱한 기억을 지웠다
        CharacterMemoryRepository repo = mock(CharacterMemoryRepository.class);
        CharacterMemory known = memory(CharacterMemory.PROFILE, "사용자는 디자이너", NOW);
        // 저장된 행처럼 id를 준다 (없으면 결정 모델을 부르기 전에 NPE로 끝나 아래 검사가 늘 통과했다)
        org.springframework.test.util.ReflectionTestUtils.setField(known, "id", 7L);
        when(repo.findByUserIdAndCharacterIdOrderById(1, 2)).thenReturn(List.of(known));
        com.capsule.dialogue.client.Decider decider = mock(com.capsule.dialogue.client.Decider.class);
        when(decider.decide(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyMap(),
                        org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Map.of(
                        "memory", new com.capsule.dialogue.client.Decider.Decision("DELETE_" + known.getId(), 0.3)));
        com.capsule.dialogue.client.LlmGateway llm = mock(com.capsule.dialogue.client.LlmGateway.class);
        MemoryKeeper keeper = new MemoryKeeper(
                decider,
                llm,
                repo,
                null,
                RuntimeSettings.fixed(YmlDefaults.DIALOGUE),
                Clock.fixed(NOW, ZoneOffset.UTC));
        com.capsule.content.api.ContentTypes.CharacterInfo chaerin =
                mock(com.capsule.content.api.ContentTypes.CharacterInfo.class);
        when(chaerin.id()).thenReturn(2L);
        when(chaerin.name()).thenReturn("채린");

        keeper.afterTurn(chaerin, 1, UUID.randomUUID(), "나 디자인 그만둘까 봐", List.of(), null);

        org.mockito.Mockito.verify(repo, org.mockito.Mockito.never()).delete(org.mockito.ArgumentMatchers.any());
        // 결정 모델은 오늘 날짜 · 요일과 기억마다 알게 된 때를 본다 (12/4)
        org.mockito.ArgumentCaptor<String> state = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(decider)
                .decide(state.capture(), org.mockito.ArgumentMatchers.anyMap(), org.mockito.ArgumentMatchers.any());
        assertThat(state.getValue()).startsWith("오늘: 2026-11-30 (월)\n").contains("(11/30, 아까) 사용자는 디자이너");

        // 새로 기억하기도 같은 문턱 (12/4): 낮은 확신의 ADD가 쓸모없는 기억을 쌓았다. 쓰기 LLM까지 안 간다
        when(decider.decide(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyMap(),
                        org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Map.of("memory", new com.capsule.dialogue.client.Decider.Decision("ADD", 0.3)));
        keeper.afterTurn(chaerin, 1, UUID.randomUUID(), "너 보는 중", List.of(), null);
        org.mockito.Mockito.verifyNoInteractions(llm);
        // 대조: 확신이 넘으면 쓰기 LLM을 부른다
        when(decider.decide(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyMap(),
                        org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Map.of("memory", new com.capsule.dialogue.client.Decider.Decision("ADD", 0.9)));
        keeper.afterTurn(chaerin, 1, UUID.randomUUID(), "나 다음 주에 이사 가", List.of(), null);
        org.mockito.Mockito.verify(llm)
                .complete(
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void onlyJamoOrDotsSkipsTheMemoryWriter() {
        for (String nothing : List.of("ㅇㅇ", "ㅋㅋㅋㅋ", "…", "ㅎㅎ!"))
            assertThat(MateScene.reactionOnly(nothing)).as(nothing).isTrue();
        // 심심하다는 말 · 되묻기 · 우는 말은 돌린다 (사실이 담길 수 있다)
        for (String something : List.of("요즘 심심해서 기타 배워", "왜?", "ㅠㅠ 면접 망함"))
            assertThat(MateScene.reactionOnly(something)).as(something).isFalse();
    }
}
