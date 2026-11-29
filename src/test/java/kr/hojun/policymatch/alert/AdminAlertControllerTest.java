package kr.hojun.policymatch.alert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import kr.hojun.policymatch.admin.AdminToken;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 알림 시험 API (12/18). 스프링 없이 토큰 확인과 보내기만 본다. */
class AdminAlertControllerTest {

    private final FakeAlertSender alert = new FakeAlertSender();
    private final AdminAlertController controller = new AdminAlertController(alert, new AdminToken("test-token"));

    @Test
    void 토큰이_맞으면_시험_알림을_한_건_보낸다() {
        controller.send("test-token");

        assertEquals(List.of(AdminAlertController.MESSAGE), alert.sent);
    }

    @Test
    void 토큰이_없거나_틀리면_401이고_보내지_않는다() {
        ResponseStatusException none = assertThrows(ResponseStatusException.class, () -> controller.send(null));
        ResponseStatusException wrong = assertThrows(ResponseStatusException.class, () -> controller.send("nope"));

        assertEquals(HttpStatus.UNAUTHORIZED, none.getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, wrong.getStatusCode());
        assertEquals(0, alert.sent.size());
    }
}
