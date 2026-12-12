package kr.hojun.policymatch.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.hojun.policymatch.normalize.ServiceNotes;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI 입력 글 (D-039 · D-042 ②). 기준 구현(파이썬)과 같은 결과인지 확인한다.
 * 정답 세트의 근거는 파이썬 normalize() 로 검사를 통과했다 → Java 가 다른 글을 만들면 12/13 채점이 어긋난다.
 */
class GuideTextTest {

    private static final Path RAW = Path.of("docs/guide-gold/raw-2026-12-11.jsonl");
    private static final Path EXPECTED = Path.of("src/test/resources/guide/ai-input-2026-12-11.jsonl");
    private static final Path PYTHON = Path.of("scripts/guide-gold-build.py");

    private final ObjectMapper mapper = JsonMapper.builder().build();

    @Test
    void 글자_그대로의_역슬래시_기호를_풀고_HTML_기호와_가운뎃점을_통일한다() {
        String raw = "  신청 후\\n관할 센터 \\\"심사\\\"\\t후 연락&middot;안내 &amp;middot; 주민등록표ㆍ등본･사본\\r\\n끝  ";
        assertEquals("신청 후\n관할 센터 \"심사\" 후 연락·안내 · 주민등록표·등본·사본\n끝", GuideText.normalize(raw));
    }

    @Test
    void 빈_값은_빈_글이다() {
        assertEquals("", GuideText.normalize(null));
        assertEquals("", GuideText.aiInput("   "));
    }

    @Test
    void 정규화기_안내_문구는_줄_전체가_같을_때만_뺀다() {
        String support = "안내: " + ServiceNotes.MYHOME_QUALIFICATION + "\n공급 유형: 행복주택\n금액 안내: " + ServiceNotes.MYHOME_AMOUNT;
        GuideText.Stripped s = GuideText.stripServiceNotes(support);
        assertEquals("공급 유형: 행복주택", s.text());
        assertEquals(2, s.removedLines());

        // 기관 원문 안에 같은 말이 섞여 있으면(줄 전체가 같지 않으면) 지우지 않는다
        String agencyText = "자세한 " + ServiceNotes.ALIO_PROCESS + " 바랍니다";
        assertEquals(agencyText, GuideText.aiInput(agencyText));
    }

    @Test
    void 안내_문구_5줄이_기준_구현_파이썬과_같다() throws IOException {
        String py = Files.readString(PYTHON, StandardCharsets.UTF_8);
        Matcher block = Pattern.compile("SERVICE_NOTES = \\((.*?)\\n\\)", Pattern.DOTALL).matcher(py);
        assertTrue(block.find(), "guide-gold-build.py 에 SERVICE_NOTES 가 없음");
        List<String> python = new ArrayList<>();
        Matcher str = Pattern.compile("\"([^\"]*)\"").matcher(block.group(1));
        while (str.find()) {
            python.add(str.group(1));
        }
        assertEquals(python, ServiceNotes.AI_EXCLUDED_LINES, "한쪽만 고치면 빼기가 조용히 실패한다 — 둘 다 고칠 것");
    }

    @Test
    void 스냅숏_21건의_AI_입력이_파이썬_결과와_한_글자도_다르지_않다() throws IOException {
        Map<Long, JsonNode> expected = new HashMap<>();
        for (String line : Files.readAllLines(EXPECTED, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) {
                JsonNode n = mapper.readTree(line);
                expected.put(Long.parseLong(n.path("id").toString()), n);
            }
        }
        List<RawSnapshot.Row> rows = RawSnapshot.read(RAW, mapper);
        assertEquals(21, rows.size());
        int withNotes = 0;
        for (RawSnapshot.Row row : rows) {
            JsonNode exp = expected.get(row.id());
            assertEquals(RawSnapshot.text(exp.path("input"), mapper), GuideInput.build(row.columns()), "정책 " + row.id());

            int removed = 0;
            for (GuideInput.Field f : GuideInput.FIELDS) {
                removed += GuideText.stripServiceNotes(row.columns().get(f.column())).removedLines();
            }
            assertEquals(Integer.parseInt(exp.path("removed_lines").toString()), removed, "정책 " + row.id() + " 뺀 줄 수");
            if (removed > 0) {
                withNotes++;
            }
        }
        // 12/11 측정: 정답 정책 중 안내 문구가 섞인 것 6개(마이홈 3 · 잡알리오 2 · 클린아이 1)
        assertEquals(6, withNotes);
    }

    @Test
    void AI_입력에는_나이_칸과_안내_문구가_없다() {
        Map<String, String> columns = new HashMap<>();
        columns.put("title", "행복주택 모집공고");
        columns.put("extra_qualification", ServiceNotes.MYHOME_QUALIFICATION);
        columns.put("support_content", "안내: " + ServiceNotes.MYHOME_QUALIFICATION + "\n월 임대료: 39,840원");
        columns.put("min_age", "19");
        String input = GuideInput.build(columns);
        assertEquals("[제목]\n행복주택 모집공고\n\n[지원 내용]\n월 임대료: 39,840원", input);
        assertFalse(input.contains("19"), "나이 칸은 보내지 않는다");
    }
}
