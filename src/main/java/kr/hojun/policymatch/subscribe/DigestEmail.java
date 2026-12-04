package kr.hojun.policymatch.subscribe;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.collect.Source;
import kr.hojun.policymatch.mail.OutgoingEmail;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.subscribe.SubscriptionStore.DueSubscription;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * 주간 요약 메일.
 *
 *  - 두 묶음: 지난 요약 이후 새로 들어온 내 조건의 정책 · 7일 안에 마감되는 정책.
 *    묶음마다 최대 MAX_PER_SECTION 건이고, 나머지는 '외 n건'으로 적는다.
 *  - 정책 링크는 상세 페이지(/p/{id})다. 이 서비스는 판정이 아니라 필터이므로, 최종 자격은 신청처에서 확인하라고 적는다.
 *  - 수신거부는 두 가지 방법을 제공한다.
 *    1. 본문 링크 /unsubscribe.html#t=토큰: 누르면 페이지가 바로 해지한다(1클릭). 토큰은 # 뒤라 접속 기록에 남지 않는다.
 *    2. 메일 헤더 List-Unsubscribe + List-Unsubscribe-Post(RFC 8058): Gmail · 네이버 같은 메일 앱의 '구독 취소' 버튼이
 *       이 주소로 POST 를 보내, 사이트를 열지 않고도 해지된다. 헤더의 주소는 메일 앱이 그대로 호출하므로 토큰이 쿼리(?t=)에 있다.
 *  - 소득 · 취업 상태 값은 쓰지 않는다(본문이 발송 업체 기록에 30일 남는다). 전체 결과 링크에도 나이 · 시도만 담는다.
 *  - 정책 제목은 외부 API 에서 온 글이므로 HTML 에 넣을 때 이스케이프한다.
 *
 * 배경: docs/decisions.md D-001 · D-030 · D-032
 */
@Component
public class DigestEmail {

    /** 묶음마다 본문에 적는 최대 건수. 나머지는 사이트에서 본다. */
    static final int MAX_PER_SECTION = 10;
    /** '마감 임박' 기준: 오늘부터 이 날수 안에 마감. */
    static final int CLOSING_DAYS = 7;

    private final String baseUrl;
    private final ConfirmEmail confirmEmail;

    public DigestEmail(@Value("${subscribe.base-url:https://chajaga.com}") String baseUrl, ConfirmEmail confirmEmail) {
        String url = baseUrl == null ? "" : baseUrl.strip();
        this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.confirmEmail = confirmEmail;
    }

    /** 수신거부 API 주소(메일 헤더용, RFC 8058). */
    String oneClickUrl(String token) {
        return baseUrl + "/api/v1/subscriptions/unsubscribe?t=" + token;
    }

    /** 본문의 수신거부 링크(누르면 바로 해지하는 페이지). */
    String unsubscribePageUrl(String token) {
        return baseUrl + "/unsubscribe.html#t=" + token;
    }

    public OutgoingEmail build(DueSubscription sub, List<MatchedPolicy> fresh, List<MatchedPolicy> closing, LocalDate today) {
        MatchRequest c = new MatchRequest(sub.age(), sub.sido(), sub.income(), sub.job());
        String conditions = confirmEmail.conditionText(c);
        String sidoText = confirmEmail.sidoName(sub.sido());

        StringBuilder subject = new StringBuilder("[찾아가] ").append(sub.age()).append("세 · ").append(sidoText).append(" — ");
        if (!fresh.isEmpty()) {
            subject.append("새 정책 ").append(fresh.size()).append("건");
        }
        if (!closing.isEmpty()) {
            subject.append(fresh.isEmpty() ? "" : " · ").append("마감 임박 ").append(closing.size()).append("건");
        }

        String allResults = baseUrl + "/#age=" + sub.age() + "&sido=" + sub.sido();
        String unsubscribe = unsubscribePageUrl(sub.unsubscribeToken());

        StringBuilder text = new StringBuilder();
        text.append("찾아가(chajaga.com) 주간 정책 알림입니다.\n");
        text.append("조건: ").append(conditions).append("\n\n");
        appendText(text, "지난 알림 이후 새로 올라온 정책", fresh, today);
        appendText(text, CLOSING_DAYS + "일 안에 마감되는 정책", closing, today);
        text.append("전체 결과 보기 (나이 · 시도만 담은 링크): ").append(allResults).append("\n");
        text.append("최종 자격과 지원 내용은 각 정책의 신청처에서 확인하세요.\n\n");
        text.append("이 메일은 찾아가에서 '새 정책 알림'을 신청하고 확인하신 분께 ")
                .append(SubscriptionStore.DIGEST_DAYS).append("일마다 보냅니다.\n");
        text.append("수신거부 (누르면 바로 해지됩니다): ").append(unsubscribe).append("\n");

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;max-width:560px;margin:0 auto;padding:16px;color:#222;line-height:1.6\">");
        html.append("<p style=\"font-size:16px;margin:0 0 4px\"><strong>찾아가</strong> 주간 정책 알림</p>");
        html.append("<p style=\"font-size:13px;color:#666;margin:0 0 16px\">조건: ").append(esc(conditions)).append("</p>");
        appendHtml(html, "지난 알림 이후 새로 올라온 정책", fresh, today);
        appendHtml(html, CLOSING_DAYS + "일 안에 마감되는 정책", closing, today);
        html.append("<p style=\"margin:16px 0 4px;font-size:14px\"><a href=\"").append(esc(allResults))
                .append("\" style=\"color:#1a5fb4\">전체 결과 보기</a> <span style=\"color:#888;font-size:12px\">(나이 · 시도만 담은 링크)</span></p>");
        html.append("<p style=\"margin:0 0 16px;font-size:13px;color:#666\">최종 자격과 지원 내용은 각 정책의 신청처에서 확인하세요.</p>");
        html.append("<p style=\"margin:0;font-size:12px;color:#888\">이 메일은 찾아가에서 '새 정책 알림'을 신청하고 확인하신 분께 ")
                .append(SubscriptionStore.DIGEST_DAYS).append("일마다 보냅니다. ")
                .append("<a href=\"").append(esc(unsubscribe)).append("\" style=\"color:#888\">수신거부</a> (누르면 바로 해지됩니다)</p>");
        html.append("</div>");

        Map<String, String> headers = Map.of(
                "List-Unsubscribe", "<" + oneClickUrl(sub.unsubscribeToken()) + ">",
                "List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        // 같은 구독 · 같은 '새 정책' 시작 시각이면 같은 키 → 처리 표시 전에 다시 실행돼도 한 번만 간다. 처리 후에는 since 가 바뀐다
        String idempotencyKey = "digest-" + sub.id() + "-" + sub.since().toLocalDate() + "T" + sub.since().toLocalTime().withNano(0);

        return new OutgoingEmail(sub.email(), subject.toString(), text.toString(), html.toString(), headers, idempotencyKey);
    }

    private void appendText(StringBuilder out, String heading, List<MatchedPolicy> list, LocalDate today) {
        if (list.isEmpty()) {
            return;
        }
        out.append("■ ").append(heading).append(" (").append(list.size()).append("건)\n");
        for (MatchedPolicy p : list.subList(0, Math.min(list.size(), MAX_PER_SECTION))) {
            out.append("- ").append(p.title()).append(" [").append(sourceLabel(p.source())).append("] · ")
                    .append(deadline(p, today)).append("\n  ").append(policyUrl(p)).append("\n");
        }
        if (list.size() > MAX_PER_SECTION) {
            out.append("  외 ").append(list.size() - MAX_PER_SECTION).append("건은 사이트에서 확인하세요.\n");
        }
        out.append("\n");
    }

    private void appendHtml(StringBuilder out, String heading, List<MatchedPolicy> list, LocalDate today) {
        if (list.isEmpty()) {
            return;
        }
        out.append("<p style=\"font-size:15px;margin:16px 0 6px\"><strong>").append(esc(heading)).append("</strong> ")
                .append(list.size()).append("건</p><ul style=\"margin:0;padding-left:18px\">");
        for (MatchedPolicy p : list.subList(0, Math.min(list.size(), MAX_PER_SECTION))) {
            out.append("<li style=\"margin:0 0 6px\"><a href=\"").append(esc(policyUrl(p))).append("\" style=\"color:#1a5fb4\">")
                    .append(esc(p.title())).append("</a> <span style=\"color:#666;font-size:13px\">")
                    .append(esc(sourceLabel(p.source()))).append(" · ").append(esc(deadline(p, today))).append("</span></li>");
        }
        out.append("</ul>");
        if (list.size() > MAX_PER_SECTION) {
            out.append("<p style=\"margin:4px 0 0;font-size:13px;color:#666\">외 ").append(list.size() - MAX_PER_SECTION)
                    .append("건은 사이트에서 확인하세요.</p>");
        }
    }

    private String policyUrl(MatchedPolicy p) {
        return baseUrl + "/p/" + p.id();
    }

    /** 마감 표시 문구. 화면 배지와 같은 표현: 마감 M/D (D-n) · 오늘 마감 · 상시 · 신청기간 확인 */
    static String deadline(MatchedPolicy p, LocalDate today) {
        LocalDate end = p.applyEndDate();
        if (end == null) {
            return p.periodNeedsCheck() ? "신청기간 확인" : "상시";
        }
        long days = ChronoUnit.DAYS.between(today, end);
        String date = end.getMonthValue() + "/" + end.getDayOfMonth();
        return days == 0 ? "오늘 마감 (" + date + ")" : "마감 " + date + " (D-" + days + ")";
    }

    private static String sourceLabel(String code) {
        try {
            return Source.fromCode(code).label();
        } catch (RuntimeException e) {
            return code == null ? "" : code;
        }
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }
}
