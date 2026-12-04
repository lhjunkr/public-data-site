package kr.hojun.policymatch.alert;

import java.util.Map;
import kr.hojun.policymatch.admin.AdminToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 알림 시험 발송 API. 앱 → 디스코드 경로가 살아 있는지 사람이 직접 확인할 때 부른다.
 *
 * 웹훅 주소나 서버 설정(.env · compose)을 바꾼 뒤, 진짜 장애가 날 때까지 기다리지 않고 바로 확인하려고 만들었다.
 * AlertSender 는 발송에 실패해도 예외를 던지지 않으므로(본 작업 보호), 도착 여부는 디스코드에서 확인한다.
 * 다른 관리용 API 와 같이 X-Admin-Token 이 있어야 한다.
 *
 * 배경: docs/decisions.md D-026
 */
@RestController
@RequestMapping("/api/v1/admin/alert-test")
public class AdminAlertController {

    static final String MESSAGE = "[chajaga] 알림 시험 — 앱(관리 API). 이 글이 보이면 앱 → 디스코드 경로가 살아 있습니다.";

    private final AlertSender alert;
    private final AdminToken adminToken;

    public AdminAlertController(AlertSender alert, AdminToken adminToken) {
        this.alert = alert;
        this.adminToken = adminToken;
    }

    @PostMapping
    public Map<String, Object> send(@RequestHeader(value = "X-Admin-Token", required = false) String token) {
        adminToken.check(token);
        alert.send(MESSAGE);
        return Map.of("requested", true, "check", "디스코드 #alerts 에 시험 글이 왔는지 확인하십시오");
    }
}
