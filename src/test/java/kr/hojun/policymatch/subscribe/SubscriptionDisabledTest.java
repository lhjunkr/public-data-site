package kr.hojun.policymatch.subscribe;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Resend 키가 없을 때. 운영 서버에 키를 넣기 전에 배포돼도 사이트는 그대로이고 구독만 꺼진다.
 * build.gradle 이 mail.resend.api-key 를 비우므로, 가짜 발송기 없이 띄우면 실제 발송기(ResendEmailSender)가 꺼진 상태다.
 * 503 이 나온다 = CSRF(403)에 막히지 않고 컨트롤러까지 갔다.
 *
 * 배경: docs/decisions.md D-032
 */
@SpringBootTest
class SubscriptionDisabledTest {

    @Autowired WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void 키가_없으면_알림_받기를_숨기고_신청은_503() throws Exception {
        mvc.perform(get("/api/v1/subscriptions/available"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));

        mvc.perform(post("/api/v1/subscriptions").with(request -> {
                            request.setRemoteAddr("10.26.1.1");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"t-off@example.com\",\"age\":25,\"sido\":\"11\",\"consent\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("알림 구독은 아직 준비 중입니다."));
    }
}
