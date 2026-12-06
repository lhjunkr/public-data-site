package kr.hojun.policymatch.alert;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 알림 시험 API. 스프링 없이 발송만 확인한다.
 * 권한(ADMIN 만)은 컨트롤러가 아니라 시큐리티 규칙이 확인하므로 AdminAccessTest · SecurityRulesTest 에서 본다(D-036).
 */
class AdminAlertControllerTest {

    private final FakeAlertSender alert = new FakeAlertSender();
    private final AdminAlertController controller = new AdminAlertController(alert);

    @Test
    void 부르면_시험_알림을_한_건_보낸다() {
        controller.send();

        assertEquals(List.of(AdminAlertController.MESSAGE), alert.sent);
    }
}
