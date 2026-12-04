package kr.hojun.policymatch.page;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 정책 마감일 하나를 캘린더 파일(.ics, iCalendar RFC 5545)로 만든다.
 *
 * [형식 규칙] 지키지 않으면 캘린더 앱이 파일을 거절하거나 글자가 깨진다.
 *  - 줄 끝은 CRLF(\r\n). LF 만 쓰면 일부 앱(아웃룩 등)이 읽지 못한다.
 *  - 한 줄은 75옥텟(바이트)까지. 넘으면 CRLF + 공백 한 칸으로 접는다. 한글은 UTF-8 로 3바이트라 글자 수가 아니라 바이트로 센다.
 *    바이트 중간에서 자르면 글자가 깨지므로 글자 경계에서 자른다.
 *  - TEXT 값 안의 \ ; , 줄바꿈은 \\ \; \, \n 으로 바꾼다. 쉼표 · 세미콜론은 값 구분자라 그대로 두면 값이 잘린다.
 *
 * [일정 형태]
 *  - 마감일 하루 종일 일정: DTSTART;VALUE=DATE:마감일, DTEND 는 다음 날(끝 날짜는 포함하지 않음).
 *    시간대가 없는 날짜라 어디서 열어도 그날이다.
 *  - UID 를 정책마다 고정한다(policy-{id}-deadline@chajaga.com). 같은 파일을 다시 넣으면 앱이 같은 일정으로 알아보고 갱신한다.
 *  - 알림 2개: 3일 전 오전 9시(-P2DT15H = 마감일 0시에서 2일 15시간 전) · 당일 오전 9시(PT9H).
 *    애플 · 아웃룩 캘린더는 이 알림을 따르고, 구글 캘린더는 가져온 파일의 알림을 무시한다(앱 기본 알림을 쓴다).
 *  - TRANSP:TRANSPARENT: 하루 종일 "바쁨"으로 잡히지 않게 한다(마감일은 약속이 아니다).
 *
 * 배경: docs/decisions.md D-035
 */
public final class DeadlineCalendar {

    static final String CRLF = "\r\n";
    static final int MAX_LINE_OCTETS = 75;

    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private DeadlineCalendar() {
    }

    /**
     * .ics 파일 내용을 만든다.
     *
     * @param id       정책 id(UID · 파일 이름에 쓴다)
     * @param title    정책 이름(화면에 보이는 글 그대로 넘긴다. 이스케이프는 여기서 한다)
     * @param deadline 마감일
     * @param pageUrl  상세 페이지 주소(https://chajaga.com/p/{id})
     * @param now      파일 생성 시각(DTSTAMP, UTC 로 적는다)
     */
    public static String of(long id, String title, LocalDate deadline, String pageUrl, Instant now) {
        String name = title == null || title.isBlank() ? "정책" : title.strip();
        List<String> lines = new ArrayList<>();
        lines.add("BEGIN:VCALENDAR");
        lines.add("VERSION:2.0");
        lines.add("PRODID:-//chajaga.com//policy deadline//KO");
        lines.add("CALSCALE:GREGORIAN");
        lines.add("METHOD:PUBLISH");
        lines.add("BEGIN:VEVENT");
        lines.add("UID:policy-" + id + "-deadline@chajaga.com");
        lines.add("DTSTAMP:" + STAMP.format(now));
        lines.add("DTSTART;VALUE=DATE:" + DATE.format(deadline));
        lines.add("DTEND;VALUE=DATE:" + DATE.format(deadline.plusDays(1)));
        lines.add("SUMMARY:" + text("[마감] " + name));
        lines.add("DESCRIPTION:" + text("찾아가에서 추가한 신청 마감일입니다. 마감 시각과 최종 자격은 신청처에서 확인하세요.\n" + pageUrl));
        lines.add("URL:" + pageUrl);
        lines.add("TRANSP:TRANSPARENT");
        alarm(lines, "-P2DT15H", "[마감 3일 전] " + name);
        alarm(lines, "PT9H", "[오늘 마감] " + name);
        lines.add("END:VEVENT");
        lines.add("END:VCALENDAR");

        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            out.append(fold(line)).append(CRLF);
        }
        return out.toString();
    }

    /** 내려받을 파일 이름. */
    public static String fileName(long id) {
        return "chajaga-deadline-" + id + ".ics";
    }

    private static void alarm(List<String> lines, String trigger, String description) {
        lines.add("BEGIN:VALARM");
        lines.add("ACTION:DISPLAY");
        lines.add("DESCRIPTION:" + text(description));
        lines.add("TRIGGER:" + trigger);
        lines.add("END:VALARM");
    }

    /** TEXT 값 이스케이프. 역슬래시를 가장 먼저 바꾼다(나중에 바꾸면 \; 의 \ 까지 두 번 바뀐다). */
    static String text(String value) {
        return value
                .replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n")
                .replaceAll("\\p{Cntrl}", " ");   // 탭 등 남은 제어 문자는 공백으로 바꾼다
    }

    /** 75옥텟마다 CRLF + 공백으로 접는다. 이어지는 줄은 맨 앞 공백 1옥텟을 포함해 75옥텟이다. */
    static String fold(String line) {
        StringBuilder out = new StringBuilder(line.length() + 16);
        int octets = 0;
        for (int i = 0; i < line.length(); ) {
            int codePoint = line.codePointAt(i);
            int length = utf8Length(codePoint);
            if (octets + length > MAX_LINE_OCTETS) {
                out.append(CRLF).append(' ');
                octets = 1;
            }
            out.appendCodePoint(codePoint);
            octets += length;
            i += Character.charCount(codePoint);
        }
        return out.toString();
    }

    private static int utf8Length(int codePoint) {
        if (codePoint < 0x80) {
            return 1;
        }
        if (codePoint < 0x800) {
            return 2;
        }
        return codePoint < 0x10000 ? 3 : 4;
    }
}
