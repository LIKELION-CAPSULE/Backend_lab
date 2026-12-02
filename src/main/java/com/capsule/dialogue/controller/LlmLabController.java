package com.capsule.dialogue.controller;

import com.capsule.common.error.ApiException;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.domain.PromptKey;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.EpisodesResponse;
import com.capsule.dialogue.dto.EvalCaseRequest;
import com.capsule.dialogue.dto.EvalCaseView;
import com.capsule.dialogue.dto.EvalResultView;
import com.capsule.dialogue.dto.EvalRunRequest;
import com.capsule.dialogue.dto.EvalRunView;
import com.capsule.dialogue.dto.LabMeta;
import com.capsule.dialogue.dto.LabSessionRequest;
import com.capsule.dialogue.dto.LabSessionView;
import com.capsule.dialogue.dto.LabTurnRequest;
import com.capsule.dialogue.dto.LabTurnView;
import com.capsule.dialogue.dto.LabVoice;
import com.capsule.dialogue.dto.PlaygroundRequest;
import com.capsule.dialogue.dto.PlaygroundResult;
import com.capsule.dialogue.dto.PromptRequest;
import com.capsule.dialogue.dto.PromptView;
import com.capsule.dialogue.dto.RatingRequest;
import com.capsule.dialogue.dto.UsageSummary;
import com.capsule.dialogue.dto.UsageView;
import com.capsule.dialogue.service.CharacterContents;
import com.capsule.dialogue.service.EpisodeService;
import com.capsule.dialogue.service.EvalService;
import com.capsule.dialogue.service.LabService;
import com.capsule.dialogue.service.PromptService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * LLM 실험실 (내부 품질 테스트, ADR 0022). capsule.llm.lab.enabled=true일 때만 생긴다 (local 기본 켬, 서버는 CAPSULE_LLM_LAB_ENABLED로 켜고 관리자 로그인, ADR 0027).
 * 화면: GET /internal/llm-lab. 요청 예시: http/llm-lab.http
 * 명세(api.md) 밖의 내부 도구라 Swagger에서 뺀다 (SwaggerTest: Swagger에는 명세 API만)
 */
@Hidden
@RestController
@RequestMapping("/internal/llm-lab")
@ConditionalOnProperty(name = "capsule.llm.lab.enabled", havingValue = "true")
@RequiredArgsConstructor
public class LlmLabController {

    private final LabService lab;
    private final EvalService eval;
    private final com.capsule.dialogue.service.QualityService quality;
    private final PromptService prompts;
    private final CharacterContents contents;
    private final CharacterContentSeeder seeder;
    private final com.capsule.dialogue.service.LabVoiceService voices;
    private final EpisodeService episodes;

    // --- 캐릭터 설정 (DB가 원본, ADR 0022 결정 15) ---

    @GetMapping("/api/characters/{id}/content")
    public CharacterContent content(@PathVariable long id) {
        return contents.find(id).orElseThrow(() -> new ApiException(DialogueErrorCode.CONTENT_NOT_FOUND));
    }

    /**
     * 이 설정이 파일(profile.yml)과 어떤 관계인지: 실험실에서 고친 설정은 파일 버전이 올라가도 시작할 때 덮지 않으므로,
     * fileVersion &gt; version이면 실험실이 "파일에 새 버전"과 [파일 값으로 바꾸기](reseed)를 띄운다
     *
     * @param fileVersion 그 폴더의 profile.yml이 없으면 null
     * @param labEditedAt 파일 값 그대로면 null
     */
    public record ContentSource(String code, int version, Integer fileVersion, Instant labEditedAt) {}

    @GetMapping("/api/characters/{id}/content/source")
    public ContentSource contentSource(@PathVariable long id) {
        CharacterContent c = content(id);
        return new ContentSource(
                c.code(),
                c.version(),
                seeder.fileVersion(c.code()).orElse(null),
                contents.labEditedAt(c.code()).orElse(null));
    }

    /** 설정 전체를 이 내용으로 바꾼다 (GET으로 받은 JSON을 고쳐서 보낸다). 바로 서비스 답장에 쓰인다 */
    @PutMapping("/api/characters/{id}/content")
    public CharacterContent replaceContent(@PathVariable long id, @RequestBody CharacterContent body) {
        if (body.characterId() != id) throw new ApiException(DialogueErrorCode.CHARACTER_ID_MISMATCH);
        contents.replace(body);
        return content(id);
    }

    /** git의 처음 값(classpath:characters/{code}/)으로 덮어쓴다 */
    @PostMapping("/api/characters/reseed/{code}")
    public CharacterContent reseed(@PathVariable String code) {
        long id = seeder.seed(code, true).orElseThrow(() -> new ApiException(DialogueErrorCode.CHARACTER_NOT_FOUND));
        contents.evict(id);
        return content(id);
    }

    @GetMapping({"", "/"})
    public ResponseEntity<Resource> page() {
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(new ClassPathResource("llm-lab/index.html"));
    }

    @GetMapping("/api/meta")
    public LabMeta meta() {
        return lab.meta();
    }

    // --- 프롬프트 버전 ---

    @GetMapping("/api/prompts")
    public List<PromptView> prompts(
            @RequestParam(required = false) String key, @RequestParam(required = false) Long characterId) {
        return prompts.search(key, characterId).stream().map(PromptView::from).toList();
    }

    @PostMapping("/api/prompts")
    public PromptView createPrompt(@Valid @RequestBody PromptRequest r) {
        return PromptView.from(prompts.create(key(r.key()), r.characterId(), r.body(), r.note(), r.activate()));
    }

    @PostMapping("/api/prompts/{id}/activate")
    public PromptView activate(@PathVariable long id) {
        return PromptView.from(prompts.activate(id));
    }

    @GetMapping("/api/prompts/active")
    public Map<String, PromptView> active(@RequestParam long characterId) {
        Map<String, PromptView> set = new LinkedHashMap<>();
        prompts.activeSet(characterId).forEach((k, v) -> set.put(k, PromptView.from(v)));
        return set;
    }

    // --- 실험 대화방 ---

    @GetMapping("/api/sessions")
    public List<LabSessionView> sessions() {
        return lab.sessions();
    }

    @PostMapping("/api/sessions")
    public LabSessionView createSession(@RequestBody LabSessionRequest r) {
        return lab.create(r);
    }

    @GetMapping("/api/sessions/{id}")
    public LabSessionView session(@PathVariable long id) {
        return lab.session(id);
    }

    @PatchMapping("/api/sessions/{id}")
    public LabSessionView updateSession(@PathVariable long id, @RequestBody LabSessionRequest r) {
        return lab.update(id, r);
    }

    @PostMapping("/api/sessions/{id}/reset")
    public LabSessionView reset(@PathVariable long id) {
        return lab.reset(id);
    }

    @DeleteMapping("/api/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSession(@PathVariable long id) {
        lab.delete(id);
    }

    @PostMapping("/api/sessions/{id}/turns")
    public LabTurnView turn(@PathVariable long id, @Valid @RequestBody LabTurnRequest r) {
        return lab.turn(id, r.text());
    }

    @PatchMapping("/api/turns/{id}")
    public LabTurnView rateTurn(@PathVariable long id, @Valid @RequestBody RatingRequest r) {
        return lab.rate(id, r);
    }

    // --- 테스트 계정의 에피소드 (실제 계정 값, api.md 50 · 51과 같은 규칙) ---

    @GetMapping("/api/episodes")
    public EpisodesResponse episodes(@RequestParam long userId, @RequestParam long mateId) {
        return episodes.list(userId, mateId);
    }

    /** 다음 연결의 장면. 다 열렸을 때만 (아니면 EPISODE_LOCKED) */
    @PutMapping("/api/episodes")
    public EpisodesResponse chooseEpisode(
            @RequestParam long userId, @RequestParam long mateId, @RequestParam String code) {
        return episodes.choose(userId, mateId, code);
    }

    // --- 음성 테스트 (ADR 0045): 서비스 값은 안 바뀜 ---

    @GetMapping("/api/voice")
    public LabVoice.Info voiceInfo() {
        return voices.info();
    }

    @GetMapping("/api/voice/characters/{id}")
    public LabVoice.Mate voiceMate(@PathVariable long id) {
        return voices.mate(id);
    }

    @PostMapping("/api/voice/speak")
    public LabVoice.Result speak(@RequestBody LabVoice.Request r) {
        return voices.speak(r);
    }

    // --- 한 번 실행 ---

    @PostMapping("/api/playground")
    public List<PlaygroundResult> playground(@Valid @RequestBody PlaygroundRequest r) {
        return lab.playground(r);
    }

    // --- 평가 ---

    @GetMapping("/api/eval/cases")
    public List<EvalCaseView> cases() {
        return eval.cases();
    }

    @PostMapping("/api/eval/cases")
    public EvalCaseView createCase(@Valid @RequestBody EvalCaseRequest r) {
        return eval.createCase(r);
    }

    @PutMapping("/api/eval/cases/{id}")
    public EvalCaseView updateCase(@PathVariable long id, @Valid @RequestBody EvalCaseRequest r) {
        return eval.updateCase(id, r);
    }

    @DeleteMapping("/api/eval/cases/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCase(@PathVariable long id) {
        eval.deleteCase(id);
    }

    @PostMapping("/api/eval/runs")
    public EvalRunView startRun(@Valid @RequestBody EvalRunRequest r) {
        return eval.start(r);
    }

    @GetMapping("/api/eval/runs")
    public List<EvalRunView> runs() {
        return eval.runs();
    }

    @GetMapping("/api/eval/runs/{id}")
    public EvalRunView run(@PathVariable long id) {
        return eval.run(id);
    }

    @PatchMapping("/api/eval/results/{id}")
    public EvalResultView rateResult(@PathVariable long id, @Valid @RequestBody RatingRequest r) {
        return eval.rate(id, r);
    }

    // --- 캐릭터 품질 테스트: profile.yml의 quality 칸을 에피소드마다 돌린다 ---

    /** body는 실험 조건(공급자 · 모델). 결과 대화는 평가 탭에도 그대로 보인다 */
    @PostMapping("/api/characters/{id}/quality")
    public EvalRunView startQuality(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int repeats,
            @RequestParam(defaultValue = "true") boolean judge,
            @RequestBody(required = false) com.capsule.dialogue.dto.LabConfig config) {
        return quality.start(id, repeats, judge, config);
    }

    @GetMapping("/api/quality/{runId}")
    public com.capsule.dialogue.service.QualityService.Report quality(@PathVariable long runId) {
        return quality.report(runId);
    }

    // --- 호출 기록 ---

    @GetMapping("/api/usages")
    public List<UsageView> usages() {
        return lab.recentUsages();
    }

    @GetMapping("/api/usages/summary")
    public List<UsageSummary> usageSummary(@RequestParam(defaultValue = "7") int days) {
        return lab.usageSummary(days);
    }

    @GetMapping("/api/usages/trace/{traceId}")
    public List<UsageView> trace(@PathVariable UUID traceId) {
        return lab.trace(traceId);
    }

    private static PromptKey key(String key) {
        try {
            return PromptKey.of(key);
        } catch (IllegalArgumentException e) {
            throw new ApiException(DialogueErrorCode.UNKNOWN_PROMPT_KEY);
        }
    }
}
