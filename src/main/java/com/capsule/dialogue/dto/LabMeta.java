package com.capsule.dialogue.dto;

import java.util.List;
import java.util.Map;

/** 실험실 첫 화면에 필요한 설정 값 */
public record LabMeta(
        String defaultProvider,
        List<Provider> providers,
        List<String> pipelines,
        String defaultPipeline,
        List<Route> routes,
        List<Key> promptKeys,
        List<Character> characters,
        List<String> triggers,
        boolean tokenRequired) {

    public record Provider(String name, boolean ready) {}

    /** models = 공급자 → 이 용도에 쓸 모델 */
    public record Route(String purpose, String tier, int maxTokens, Double temperature, Map<String, String> models) {}

    public record Key(String key, String format, String description) {}

    /** stageNames = 친밀도 단계 1~5 이름 (없으면 빈 목록) */
    public record Character(long id, String name, List<String> stageNames) {}
}
