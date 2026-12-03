package com.capsule.dialogue.service;

import com.capsule.dialogue.dto.ChatOutcome;
import java.util.ArrayList;
import java.util.List;

/**
 * 스트리밍 중인 답장 원문(구조화 출력 JSON, ADR 0050)에서 지금까지의 대사(line 칸)만 꺼낸다 (명세 28 `reply` 이벤트).
 * 최종 답장은 끝난 뒤 MateScene.reply가 정한다: 여기 값은 미리보기일 뿐이다. 옛 세 줄 글 · {"reply": …} 형식은 지웠다 (ADR 0054)
 */
public final class ReplyStream {

    private ReplyStream() {}

    /** 지금까지의 대사 (문장들을 공백 하나로 이어 붙임). 아직 대사가 시작되지 않았으면 null */
    public static String partial(String raw) {
        List<ChatOutcome.Line> lines = lines(raw);
        return lines == null ? null : ChatOutcome.joined(lines);
    }

    /** 지금까지의 문장들: 문장마다 표정(그 문장보다 먼저 온다) · 말. 빈 문장은 뺀다. 아직 대사가 시작되지 않았으면 null */
    public static List<ChatOutcome.Line> lines(String raw) {
        if (raw == null) return null;
        String t = raw.strip();
        if (t.startsWith("```")) {
            int brace = t.indexOf('{');
            if (brace < 0) return null; // 코드 울타리만 왔다
            t = t.substring(brace);
        }
        t = first(t);
        List<String> texts = fields(t, "line");
        if (texts.isEmpty()) return null;
        return MateScene.sentences(fields(t, "expression"), texts); // 최종 답(MateScene.reply)과 같은 정리
    }

    /** 후보 둘({a, b}, ADR 0057)이면 a 부분만: "a" 칸부터 "b" 칸 앞까지. 후보가 하나(반응 · 옛 모양)면 그대로 */
    static String first(String t) {
        int a = keyAt(t, "a");
        if (a < 0) return t;
        int b = keyAt(t, "b");
        return b < 0 ? t.substring(a) : t.substring(a, b);
    }

    /**
     * 후보 둘일 때 a의 문장이 다 왔나: a의 지문 칸("narration", 문장 뒤에 온다)이 시작됐거나 "b" 칸이 시작됨. 화면 · 음성은 그 뒤에만
     * 흘린다(a가 검사에 걸리면 b로 바꾸는데 나간 글은 못 바꾼다). 지문이 다 쓰이기를 기다리지 않아 첫 글자 · 첫 소리가 그만큼 빠르다
     */
    public static boolean firstDone(String raw) {
        if (raw == null) return false;
        int a = keyAt(raw, "a");
        if (a < 0) return false;
        return keyAt(raw, "b") >= 0 || keyAt(raw.substring(a), "narration") >= 0;
    }

    /** 객체 칸 이름("a" · "b")의 자리(여는 따옴표). 따옴표 · 콜론까지 본다: 값 글 속 같은 글자는 따옴표가 이스케이프돼 안 잡힌다 */
    static int keyAt(String t, String name) {
        String quoted = "\"" + name + "\"";
        int from = 0;
        while (true) {
            int key = t.indexOf(quoted, from);
            if (key < 0) return -1;
            int i = key + quoted.length();
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
            if (i < t.length() && t.charAt(i) == ':') return key;
            from = key + 1;
        }
    }

    /** 지금까지의 글에서 offset 자리가 속한 문장의 표정 (lines를 한 글자 구분자로 이어 붙인 글 기준). 없으면 null */
    public static String faceAt(List<ChatOutcome.Line> lines, int offset) {
        int end = 0;
        for (ChatOutcome.Line l : lines) {
            end += l.content().length() + 1;
            if (offset < end) return l.emotion();
        }
        return lines.isEmpty() ? null : lines.get(lines.size() - 1).emotion();
    }

    /**
     * 스트리밍 중인 JSON 글에서 문자열 칸 하나: 지금까지 온 만큼 (닫는 따옴표 전이어도). 칸이 아직 시작 안 했으면 null.
     * 구조화 출력의 칸 이름은 스키마가 정해서 값 글 속의 같은 글자와 헷갈리지 않게 따옴표 · 콜론까지 본다
     */
    public static String field(String t, String name) {
        List<String> all = fields(t, name);
        return all.isEmpty() ? null : all.get(0);
    }

    /** 같은 이름의 칸 전부, 온 순서대로 (lines 배열의 문장마다 칸). 마지막 것은 아직 오는 중일 수 있다 */
    static List<String> fields(String t, String name) {
        List<String> out = new ArrayList<>();
        if (t == null) return out;
        String quoted = "\"" + name + "\"";
        int from = 0;
        while (true) {
            int key = t.indexOf(quoted, from);
            if (key < 0) return out;
            int i = key + quoted.length();
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
            if (i >= t.length()) return out;
            if (t.charAt(i) != ':') { // 값 글 안의 같은 글자: 다음 것을 본다
                from = i;
                continue;
            }
            i++;
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
            if (i >= t.length() || t.charAt(i) != '"') return out;
            out.add(unescape(t, i + 1));
            from = i + 1; // 값 글 안의 따옴표는 이스케이프돼 있어 칸 이름으로 잡히지 않는다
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
