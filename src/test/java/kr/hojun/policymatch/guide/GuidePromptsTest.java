package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import kr.hojun.policymatch.collect.Source;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 프롬프트 · 응답 형식 (D-039). 응답 형식이 정답 세트와 같은 칸 · 같은 허용 값이어야 12/13 채점이 칸끼리 바로 비교된다.
 */
class GuidePromptsTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final GuidePrompts prompts = new GuidePrompts();

    @Test
    void 모든_출처에_프롬프트가_있다() {
        for (Source s : Source.values()) {
            String text = prompts.systemInstruction(PromptKind.of(s));
            assertTrue(text.contains("# 반드시 지킬 규칙"), s + " 공통 규칙");
            assertTrue(text.contains("# 출처별 규칙"), s + " 출처별 규칙");
        }
        assertEquals(PromptKind.POLICY, PromptKind.ofCode("youth"));
        assertEquals(PromptKind.RECRUIT, PromptKind.ofCode("cleaneye"));
    }

    @Test
    void 응답_형식의_칸이_정답_세트와_같다() throws IOException {
        JsonNode schema = mapper.readTree(prompts.schemaJson());
        JsonNode gold = mapper.readTree(Files.readString(Path.of("docs/guide-gold/gold-2026-12-11.json"))).path("policies").get(0);

        Set<String> goldKeys = new TreeSet<>(names(gold));
        goldKeys.removeAll(Set.of("id", "set", "unsure", "memo"));   // 정답에만 있는 관리용 칸
        assertEquals(goldKeys, new TreeSet<>(names(schema.path("properties"))));
        assertEquals(goldKeys, new TreeSet<>(strings(schema.path("required"))), "모든 칸을 반드시 채우게(빈 목록 허용)");
    }

    @Test
    void 허용_값이_정답_세트_기준과_같다() {
        JsonNode schema = mapper.readTree(prompts.schemaJson());
        JsonNode props = schema.path("properties");
        // docs/guide-gold/README.md '허용 값' · scripts/guide-gold-build.py APPLY_MODES · TYPES
        assertEquals(List.of("ONLINE", "OFFLINE", "WAIT_NOTICE", "USE_ONLY", "NONE"),
                strings(props.path("apply_mode").path("properties").path("values").path("items").path("enum")));
        assertEquals(List.of("CASH", "DISCOUNT", "SAVINGS", "LOAN", "SERVICE", "HOUSING", "JOB"),
                strings(props.path("benefit").path("properties").path("types").path("items").path("enum")));
        assertEquals(List.of("예", "아니오"),
                strings(props.path("check_question").path("items").path("properties").path("pass").path("enum")));
    }

    @Test
    void 근거를_값보다_먼저_쓰게_한다() {
        // 응답은 스키마의 키 순서를 따른다 → 원문을 먼저 복사하고 그 근거로 값을 쓰게 해 지어냄을 줄인다
        JsonNode props = mapper.readTree(prompts.schemaJson()).path("properties");
        for (String key : names(props)) {
            JsonNode items = props.path(key).path("items");
            JsonNode obj = items.isMissingNode() ? props.path(key) : items;
            assertEquals("evidence", names(obj.path("properties")).get(0), key);
        }
    }

    @Test
    void 대행_대필_칸은_없다() {
        // D-041 ③: 대리 제출 · 신청 사유 대필을 하지 않는다 → 그런 내용을 담을 칸 자체를 만들지 않는다
        String schema = prompts.schemaJson();
        for (String banned : List.of("reason", "essay", "draft", "proxy", "대행", "대필")) {
            assertFalse(schema.contains(banned), banned);
        }
    }

    private static List<String> names(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.properties().forEach(e -> out.add(e.getKey()));
        return out;
    }

    private List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            out.add(RawSnapshot.text(array.get(i), mapper));
        }
        return out;
    }
}
