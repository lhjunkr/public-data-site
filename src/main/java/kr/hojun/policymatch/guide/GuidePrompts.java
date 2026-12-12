package kr.hojun.policymatch.guide;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/**
 * 추출 프롬프트 · 응답 형식(JSON 스키마) 읽기 (D-039).
 *
 * 프롬프트는 코드가 아니라 src/main/resources/guide/ 의 글 파일에 둔다.
 *  - 공통 규칙(prompt-common.md) + 출처별 규칙(prompt-{kind}.md) = 시스템 지시문
 *  - 응답 형식(schema.json) = 정답 세트(docs/guide-gold/gold-2026-12-11.json)와 같은 키 → 12/13 채점이 칸끼리 바로 비교
 *
 * VERSION 은 결과와 함께 저장한다. 나중에 프롬프트를 고치면 어느 판으로 만든 가이드인지 구분할 수 있어야
 * 정확도 비교 · 재추출 대상 고르기가 가능하다.
 */
public final class GuidePrompts {

    /** 프롬프트 판 번호. 프롬프트 · 스키마 파일을 고치면 올린다. */
    public static final String VERSION = "2026-12-12.1";

    private static final String DIR = "/guide/";

    private final String common;
    private final Map<PromptKind, String> bySource = new EnumMap<>(PromptKind.class);
    private final String schemaJson;

    public GuidePrompts() {
        this.common = read("prompt-common.md");
        for (PromptKind kind : PromptKind.values()) {
            bySource.put(kind, read(kind.resource()));
        }
        this.schemaJson = read("schema.json");
    }

    /** 시스템 지시문 = 공통 규칙 + 출처별 규칙. */
    public String systemInstruction(PromptKind kind) {
        return common.strip() + "\n\n" + bySource.get(kind).strip();
    }

    /** 응답 JSON 스키마(문자열). GeminiClient 가 요청에 넣는다. */
    public String schemaJson() {
        return schemaJson;
    }

    private static String read(String name) {
        try (InputStream in = GuidePrompts.class.getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IllegalStateException("프롬프트 파일이 없습니다: " + DIR + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
