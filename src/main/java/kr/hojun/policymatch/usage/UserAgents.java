package kr.hojun.policymatch.usage;

import java.util.regex.Pattern;

/**
 * 사람이 아닌 요청을 가려낸다.
 *
 * 쿠키도 IP 도 쓰지 않으므로 User-Agent 한 줄로만 판단한다.
 *  - 비어 있으면 사람이 아니라고 본다. 브라우저는 항상 보낸다.
 *  - 검색엔진 봇 · 링크 미리보기(카카오톡 · 페이스북) · 가동 감시 · 명령줄 도구(curl) · 부하 측정(k6)을 뺀다.
 *    그래서 운영 서버에 부하 측정을 해도 지표가 부풀지 않는다. 뺀 횟수는 excluded 로 따로 센다.
 *  - 정확한 판별은 아니다. User-Agent 는 누구나 바꿀 수 있으므로 숫자는 "대략 사람이 한 것"으로 읽는다.
 *
 * 배경: docs/decisions.md D-024
 */
public final class UserAgents {

    private static final Pattern NOT_HUMAN = Pattern.compile(String.join("|",
            "bot", "crawl", "spider", "slurp", "yeti", "daumoa",          // 검색엔진 (네이버 Yeti · 다음 Daumoa)
            "scrap", "externalhit", "preview",                            // 링크 미리보기 (kakaotalk-scrap · facebookexternalhit)
            "uptime", "monitor", "lighthouse",                            // 가동 감시 · 측정 도구
            "headless", "phantom", "selenium", "playwright",             // 자동 브라우저
            "curl", "wget", "httpie", "postman", "python", "java", "okhttp", "go-http", "node-fetch", "axios",
            "k6"),                                                        // 부하 측정 (Grafana k6)
            Pattern.CASE_INSENSITIVE);

    private UserAgents() {
    }

    public static boolean isHuman(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return false;
        }
        return !NOT_HUMAN.matcher(userAgent).find();
    }
}
