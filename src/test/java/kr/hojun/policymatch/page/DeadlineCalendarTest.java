package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * 캘린더 파일(.ics) 형식 (12/23, D-035) — RFC 5545 의 줄 끝 · 줄 접기 · 이스케이프 · 하루 종일 일정 · 알림.
 */
class DeadlineCalendarTest {

    static final Instant NOW = Instant.parse("2026-12-01T03:00:00Z");
    static final String URL = "https://chajaga.com/p/240";

    @Test
    void 마감일_하루_종일_일정과_고정_UID를_만든다() {
        String ics = DeadlineCalendar.of(240, "청년 월세 지원", LocalDate.of(2026, 12, 31), URL, NOW);

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"));
        assertTrue(ics.endsWith("END:VEVENT\r\nEND:VCALENDAR\r\n"));
        assertTrue(ics.contains("\r\nUID:policy-240-deadline@chajaga.com\r\n"));
        assertTrue(ics.contains("\r\nDTSTAMP:20261201T030000Z\r\n"));
        assertTrue(ics.contains("\r\nDTSTART;VALUE=DATE:20261231\r\n"));
        // 끝 날짜는 포함하지 않으므로 다음 날. 해가 바뀌어도 맞는다
        assertTrue(ics.contains("\r\nDTEND;VALUE=DATE:20270101\r\n"));
        assertTrue(ics.contains("\r\nSUMMARY:[마감] 청년 월세 지원\r\n"));
        assertTrue(ics.contains("\r\nURL:https://chajaga.com/p/240\r\n"));
        assertTrue(ics.contains("\r\nTRANSP:TRANSPARENT\r\n"));
    }

    @Test
    void 알림은_3일_전과_당일_오전_9시() {
        String ics = DeadlineCalendar.of(240, "t", LocalDate.of(2026, 12, 31), URL, NOW);

        assertTrue(ics.contains("\r\nTRIGGER:-P2DT15H\r\n"));
        assertTrue(ics.contains("\r\nTRIGGER:PT9H\r\n"));
        assertEquals(2, ics.split("BEGIN:VALARM", -1).length - 1);
    }

    @Test
    void 모든_줄은_CRLF로_끝나고_LF만_있는_줄이_없다() {
        String ics = DeadlineCalendar.of(240, "줄\n바꿈\r\n제목", LocalDate.of(2026, 12, 31), URL, NOW);

        assertFalse(ics.replace("\r\n", "").contains("\n"));
        assertFalse(ics.replace("\r\n", "").contains("\r"));
        // 제목 안의 줄바꿈은 글자 \n 으로 바뀐다
        assertTrue(ics.contains("SUMMARY:[마감] 줄\\n바꿈\\n제목\r\n"));
    }

    @Test
    void 쉼표_세미콜론_역슬래시는_이스케이프하고_탭은_공백으로() {
        assertEquals("A\\, B\\; C\\\\D E", DeadlineCalendar.text("A, B; C\\D\tE"));
        // 역슬래시를 먼저 바꾸므로 \; 가 \\\; 로 두 번 바뀌지 않는다
        assertEquals("\\\\\\;", DeadlineCalendar.text("\\;"));
    }

    @Test
    void 긴_한글_줄은_75바이트마다_접고_글자를_자르지_않는다() {
        String title = "청년".repeat(40) + " 월세 지원 사업 안내";
        String ics = DeadlineCalendar.of(240, title, LocalDate.of(2026, 12, 31), URL, NOW);

        for (String line : ics.split("\r\n")) {
            int octets = line.getBytes(StandardCharsets.UTF_8).length;
            assertTrue(octets <= 75, octets + "바이트: " + line);
        }
        // 접은 줄을 펴면(CRLF + 공백 제거) 원래 줄이 된다
        String unfolded = ics.replace("\r\n ", "");
        assertTrue(unfolded.contains("\r\nSUMMARY:[마감] " + title + "\r\n"));
    }

    @Test
    void 짧은_줄은_접지_않는다() {
        assertEquals("SUMMARY:abc", DeadlineCalendar.fold("SUMMARY:abc"));
        String exactly75 = "X".repeat(75);
        assertEquals(exactly75, DeadlineCalendar.fold(exactly75));
        assertEquals("X".repeat(75) + "\r\n X", DeadlineCalendar.fold("X".repeat(76)));
    }

    @Test
    void 제목이_비어_있으면_정책으로_적고_파일_이름은_id로() {
        String ics = DeadlineCalendar.of(7, "  ", LocalDate.of(2026, 1, 1), "https://chajaga.com/p/7", NOW);
        assertTrue(ics.contains("\r\nSUMMARY:[마감] 정책\r\n"));
        assertEquals("chajaga-deadline-7.ics", DeadlineCalendar.fileName(7));
    }
}
