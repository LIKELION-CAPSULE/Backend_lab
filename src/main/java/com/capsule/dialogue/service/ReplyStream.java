package com.capsule.dialogue.service;

/**
 * 스트리밍 중인 답장 원문에서 지금까지의 대사만 꺼낸다 (명세 28 `reply` 이벤트).
 * 메이트 답은 표정 · 지문 · 말 세 줄(mate.system), 공통 프롬프트는 대사 글, 옛 형식 {"reply": "대사", "emotion": "감정"}도 받는다.
 * 최종 답장은 끝난 뒤 SceneChatPipeline.spoken이 정한다: 여기 값은 미리보기일 뿐이다.
 */
public final class ReplyStream {

    private ReplyStream() {}

    private static final java.util.regex.Pattern JSON_START = java.util.regex.Pattern.compile("\\{\\s*\"");

    /** 지금까지의 대사. 아직 대사가 시작되지 않았으면 null */
    public static String partial(String raw) {
        if (raw == null) return null;
        String t = raw.strip();
        if (t.startsWith("```")) {
            int brace = t.indexOf('{');
            if (brace < 0) return null; // 코드 울타리만 왔다
            t = t.substring(brace);
        }
        if (t.isEmpty() || t.equals("{")) return null; // JSON인지 아직 모른다
        // 메이트 형식(속 · 행동 · 표정 · 말, ADR 0039): '말:' 뒤만 흘려 보낸다. 숨긴 칸은 화면에 나가지 않는다
        String mate = MateScene.partialSpoken(t);
        if (mate != null) return mate.isEmpty() ? null : mate;
        // JSON 답: "{" 다음(줄바꿈 · 공백 뒤) 따옴표. 구조화 출력은 공백을 넣을 수 있다 (ADR 0050). "{1, 2}부터 봐" 같은 대사는 글
        if (!JSON_START.matcher(t).lookingAt()) {
            // 글만 쓰는 답(기본 형식)은 그 글. 옛 습관으로 뒤에 JSON({"reply" · {"emotion")을 붙이기 시작하면 그 앞까지
            int tail = t.indexOf("{\"");
            String text = (tail < 0 ? t : t.substring(0, tail)).strip();
            return text.isEmpty() ? null : text;
        }
        // 메이트 구조화 출력(ADR 0050)은 "line", 옛 형식은 "reply"
        String line = field(t, "line");
        return line != null ? line : field(t, "reply");
    }

    /**
     * 스트리밍 중인 JSON 글에서 문자열 칸 하나: 지금까지 온 만큼 (닫는 따옴표 전이어도). 칸이 아직 시작 안 했으면 null.
     * 구조화 출력의 칸 이름은 스키마가 정해서 값 글 속의 같은 글자와 헷갈리지 않게 따옴표 · 콜론까지 본다
     */
    public static String field(String t, String name) {
        if (t == null) return null;
        String quoted = "\"" + name + "\"";
        int from = 0;
        while (true) {
            int key = t.indexOf(quoted, from);
            if (key < 0) return null;
            int i = key + quoted.length();
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
            if (i >= t.length()) return null;
            if (t.charAt(i) != ':') { // 값 글 안의 같은 글자: 다음 것을 본다
                from = i;
                continue;
            }
            i++;
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
            if (i >= t.length() || t.charAt(i) != '"') return null;
            return unescape(t, i + 1);
        }
    }

    /** from부터 닫는 따옴표(또는 끝)까지의 JSON 문자열. 끝에 걸친 이스케이프는 다음 조각을 기다린다 */
    private static String unescape(String t, int from) {
        StringBuilder out = new StringBuilder();
        for (int i = from; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"') break;
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (i + 1 >= t.length()) break;
            char e = t.charAt(++i);
            switch (e) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'r' -> out.append('\r');
                case 'b', 'f' -> {}
                case 'u' -> {
                    if (i + 4 >= t.length()) return out.toString();
                    try {
                        out.append((char) Integer.parseInt(t.substring(i + 1, i + 5), 16));
                    } catch (NumberFormatException ex) {
                        return out.toString();
                    }
                    i += 4;
                }
                default -> out.append(e); // \" \\ \/
            }
        }
        return out.toString();
    }
}
