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

    /**
     * 지금까지의 문장들: 문장마다 표정(그 문장보다 먼저 온다) · 말. 빈 문장은 뺀다. 아직 대사가 시작되지 않았으면 null.
     * 첫머리 "…"는 최종 답처럼 뗀다 (화면에 "…"가 잠깐 떴다 사라지지 않게)
     */
    public static List<ChatOutcome.Line> lines(String raw) {
        if (raw == null) return null;
        String t = raw.strip();
        if (t.startsWith("```")) {
            int brace = t.indexOf('{');
            if (brace < 0) return null; // 코드 울타리만 왔다
            t = t.substring(brace);
        }
        List<String> texts = fields(t, "line");
        if (texts.isEmpty()) return null;
        List<String> faces = fields(t, "expression");
        List<ChatOutcome.Line> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            String text = out.isEmpty() ? MateScene.unlead(texts.get(i)) : texts.get(i);
            if (text.isBlank()) continue;
            String face = i < faces.size() && !faces.get(i).isBlank() ? faces.get(i) : null;
            out.add(new ChatOutcome.Line(face, text));
        }
        return out;
    }

    /** 지금까지의 글에서 offset 자리가 속한 문장의 표정 (lines를 공백 하나로 이어 붙인 글 기준). 없으면 null */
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
