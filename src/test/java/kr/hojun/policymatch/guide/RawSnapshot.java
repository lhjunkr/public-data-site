package kr.hojun.policymatch.guide;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 원문 스냅숏(JSONL, 한 줄에 정책 1개) 읽기. 테스트와 파일럿(GuidePilot)이 같이 쓴다.
 * 만드는 곳: scripts/guide-gold-export.sh(정답 20 + 예시 1) · scripts/guide-pilot-export.sh(파일럿 추가 10)
 */
final class RawSnapshot {

    private RawSnapshot() {
    }

    static List<Row> read(Path file, ObjectMapper mapper) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<Row> rows = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode node = mapper.readTree(line);
            Map<String, String> columns = new HashMap<>();
            for (GuideInput.Field f : GuideInput.FIELDS) {
                columns.put(f.column(), text(node.path(f.column()), mapper));
            }
            rows.add(new Row(Long.parseLong(text(node.path("id"), mapper)), text(node.path("source"), mapper), columns));
        }
        return rows;
    }

    /** 문자열 노드는 JSON 이스케이프를 풀어서(readValue), 숫자는 그대로, null · 없음은 null. */
    static String text(JsonNode node, ObjectMapper mapper) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String raw = node.toString();
        return raw.startsWith("\"") ? mapper.readValue(raw, String.class) : raw;
    }

    record Row(long id, String source, Map<String, String> columns) {
    }
}
