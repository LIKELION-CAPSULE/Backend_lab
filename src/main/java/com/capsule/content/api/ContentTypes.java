package com.capsule.content.api;

import java.util.List;

/** content 모듈이 내보내는 DTO 모음. 엔티티는 밖으로 내보내지 않는다. */
public final class ContentTypes {

    private ContentTypes() {}

    /**
     * Live2D 모델. modelJsonUrl = CDN 주소 + storage_prefix + model_json_path.
     * engineUrl · playerUrl · reactionsUrl = Aliving2D 런타임 스크립트 (CDN 주소 + 버킷 루트 기준 경로, 없으면 null, 2026-11-25 확장).
     * format = CUBISM · ALIVING2D_V2, 프론트가 렌더러를 고름 (api.md 9 · 31, 2026-11-23 확장)
     */
    public record ModelInfo(
            String format,
            String modelJsonUrl,
            double scale,
            int offsetX,
            int offsetY,
            String engineUrl,
            String playerUrl,
            String reactionsUrl) {

        public static final String CUBISM = "CUBISM";

        /** 계약 확장 전 모양 (Cubism). 다른 모듈 테스트가 쓰던 생성자를 깨지 않으려고 남긴다 */
        public ModelInfo(String modelJsonUrl, double scale, int offsetX, int offsetY) {
            this(CUBISM, modelJsonUrl, scale, offsetX, offsetY);
        }

        /**
         * 엔진 주소가 없는 모양 (2026-11-25 확장 전). Cubism이거나 엔진을 아직 안 넣은 모델
         */
        public ModelInfo(String format, String modelJsonUrl, double scale, int offsetX, int offsetY) {
            this(format, modelJsonUrl, scale, offsetX, offsetY, null, null, null);
        }
    }

    /**
     * 메이트 상세 (api.md 31). 메이트 = 캐릭터. 이미지 · 소리 주소는 CDN 주소를 붙인 값, 없으면 null
     *
     * @param ageRating ALL · ADULT
     * @param stageNames 친밀도 단계 이름 (친밀도 단계에서 씀)
     */
    public record MateInfo(
            long id,
            String name,
            String oneLiner,
            String ageRating,
            List<String> hashtags,
            String illustrationUrl,
            String cardImageUrl,
            String voiceSampleUrl,
            String world,
            String myRole,
            String intro,
            ModelInfo model,
            List<String> stageNames,
            boolean comingSoon,
            boolean active) {}

    /**
     * 메이트 목소리 (ADR 0036). 칸이 null이면 운영 설정 기본값을 쓴다
     *
     * @param voice 예: coral
     * @param model 예: gpt-4o-mini-tts
     * @param instructions 말투 지시
     */
    public record VoiceInfo(String voice, String model, String instructions) {}

    public record AvatarInfo(long id, String name, String thumbnailUrl, boolean active, ModelInfo model) {}

    /**
     * 2026-11-23 스터디룸 삭제 뒤: roomId는 늘 0(룸이 없음, 생성자 모양을 지키려고 남김), personality는 해시태그 값.
     * model은 준비 중 메이트면 null
     *
     * @param profileImageUrl 캐릭터 사진 (연결 화면)
     * @param homeImageUrl 옛 홈 포스터 카드 전신 그림, 없으면 null
     */
    public record CharacterInfo(
            long id,
            long roomId,
            String name,
            String profileImageUrl,
            List<String> personality,
            String intro,
            boolean active,
            ModelInfo model,
            String homeImageUrl) {

        /**
         * @deprecated 홈 그림을 받는 생성자를 쓴다 (2026-11-06 확장).
         *     제거 예정 PR: 남은 사용처(테스트)를 옮긴 뒤 content 정리 PR (성욱)
         */
        @Deprecated(forRemoval = true)
        public CharacterInfo(
                long id,
                long roomId,
                String name,
                String profileImageUrl,
                List<String> personality,
                String intro,
                boolean active,
                ModelInfo model) {
            this(id, roomId, name, profileImageUrl, personality, intro, active, model, null);
        }
    }

    /**
     * 친밀도 해금 콘텐츠 하나 (api.md 22 relation.unlocked).
     *
     * @param type EXPRESSION · VOICE_LINE
     * @param expressionName EXPRESSION이면 모델의 표정 이름
     * @param assetUrl 보이스 대사 음성 (CDN 주소를 붙인 값), 없으면 null
     */
    public record UnlockInfo(
            long id, String type, String title, int unlockStage, String expressionName, String assetUrl) {}

    /**
     * 메이트 배경 하나 (api.md 16 backgrounds, 2026-11-23, ADR 0032).
     *
     * @param imageUrl CDN 주소를 붙인 값
     * @param guide 언제 이 배경인지 (결정 모델 보기 설명), 없으면 null
     */
    public record BackgroundInfo(String code, String name, String imageUrl, String guide, boolean isDefault) {}

    /**
     * 메이트 의상 하나 (character_outfits, ADR 0041). imageUrl은 CDN 주소를 붙인 의상 그림(없으면 null).
     * model은 이 의상의 Live2D 모델, 없으면 null (메이트 기본 모델을 쓴다)
     */
    public record OutfitInfo(String code, String name, String imageUrl, ModelInfo model) {}

    public record MotionRef(String group, String file) {}

    public record ExpressionRef(String name, String file) {}

    /** 반응 매핑에서 고른 모션·표정. 둘 다 없을 수 있음 */
    public record Reaction(MotionRef motion, ExpressionRef expression) {
        public static final Reaction NONE = new Reaction(null, null);
    }
}
