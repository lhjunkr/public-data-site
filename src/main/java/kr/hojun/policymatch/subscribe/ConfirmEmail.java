package kr.hojun.policymatch.subscribe;

import kr.hojun.policymatch.mail.OutgoingEmail;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.region.SidoNames;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * 구독 확인 메일.
 *
 *  - 링크는 확인 페이지 주소의 # 뒤에 토큰을 붙인다: https://chajaga.com/subscribe-confirm.html#t=토큰
 *    # 뒤는 브라우저가 서버로 보내지 않으므로 요청 줄 · 접속 기록에 토큰이 남지 않는다.
 *  - 링크를 여는 것만으로는 구독되지 않는다. 확인 페이지의 버튼을 눌러야 POST 가 간다.
 *    메일 보안 프로그램이 메일 속 링크를 미리 열어 보는(GET) 것만으로 구독이 켜지면 '직접 확인해야만 구독' 원칙이 깨진다.
 *  - 선택 항목(연소득 · 취업 상태)은 값을 쓰지 않고 '입력함'만 쓴다. 메일 본문은 발송 업체 기록에 30일 남기 때문이다.
 *
 * 배경: docs/decisions.md D-032 · D-034
 */
@Component
public class ConfirmEmail {

    static final String SUBJECT = "[찾아가] 알림 구독을 확인해 주세요";

    private final String baseUrl;
    private final SidoNames sidoNames;

    public ConfirmEmail(@Value("${subscribe.base-url:https://chajaga.com}") String baseUrl, SidoNames sidoNames) {
        String url = baseUrl == null ? "" : baseUrl.strip();
        this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.sidoNames = sidoNames;
    }

    public OutgoingEmail build(String to, String token, MatchRequest conditions) {
        String link = baseUrl + "/subscribe-confirm.html#t=" + token;
        String summary = conditionText(conditions);

        String text = """
                찾아가(chajaga.com) 정책 알림 구독 신청을 받았습니다.

                아래 링크를 열고 '구독 확인' 버튼을 눌러야 구독이 시작됩니다.
                %s

                신청한 조건: %s
                받는 메일: 이 조건에 맞는 새 정책과 마감이 가까운 정책을 주 1회 보내 드립니다.

                링크는 %d시간 동안만 쓸 수 있고, 확인하지 않은 신청은 자동으로 지워집니다.
                직접 신청하지 않으셨다면 이 메일을 무시하세요. 버튼을 누르지 않으면 메일이 더 가지 않습니다.
                """.formatted(link, summary, SubscriptionStore.CONFIRM_HOURS);

        String safeLink = HtmlUtils.htmlEscape(link);
        String html = """
                <div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;max-width:560px;margin:0 auto;padding:16px;color:#222;line-height:1.6">
                  <p style="font-size:16px;margin:0 0 12px"><strong>찾아가</strong> 정책 알림 구독 신청을 받았습니다.</p>
                  <p style="margin:0 0 16px">아래 버튼으로 페이지를 열고 <strong>'구독 확인'</strong>을 눌러야 구독이 시작됩니다.</p>
                  <p style="margin:0 0 20px"><a href="%s" style="display:inline-block;padding:10px 18px;background:#1a5fb4;color:#fff;border-radius:6px;text-decoration:none;font-weight:600">구독 확인 페이지 열기</a></p>
                  <p style="margin:0 0 4px;font-size:14px">신청한 조건: %s</p>
                  <p style="margin:0 0 16px;font-size:14px">받는 메일: 이 조건에 맞는 새 정책과 마감이 가까운 정책을 주 1회 보내 드립니다.</p>
                  <p style="margin:0 0 4px;font-size:13px;color:#666">링크는 %d시간 동안만 쓸 수 있고, 확인하지 않은 신청은 자동으로 지워집니다.</p>
                  <p style="margin:0 0 16px;font-size:13px;color:#666">직접 신청하지 않으셨다면 이 메일을 무시하세요. 버튼을 누르지 않으면 메일이 더 가지 않습니다.</p>
                  <p style="margin:0;font-size:12px;color:#888">버튼이 열리지 않으면 이 주소를 브라우저에 붙여 넣으세요:<br>%s</p>
                </div>
                """.formatted(safeLink, HtmlUtils.htmlEscape(summary), SubscriptionStore.CONFIRM_HOURS, safeLink);

        return new OutgoingEmail(to, SUBJECT, text, html);
    }

    /** 조건 요약 문구. 예: "25세 · 서울 · 연소득 입력함 · 취업 상태 선택 안 함" */
    String conditionText(MatchRequest c) {
        String sido = sidoName(c.sido());
        return c.age() + "세 · " + sido
                + " · 연소득 " + (c.income() == null ? "입력 안 함" : "입력함")
                + " · 취업 상태 " + (c.job() == null ? "선택 안 함" : "선택함");
    }

    /** 시도 코드 → 화면 이름(application.yml 설정의 첫 번째 이름). 설정에 없으면 코드 그대로. */
    String sidoName(String code) {
        return sidoNames.displayName(code).orElse(code);
    }
}
