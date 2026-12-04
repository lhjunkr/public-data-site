package kr.hojun.policymatch.auth;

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
 * 카카오 키가 없을 때: 로그인만 꺼지고 사이트는 그대로 동작한다.
 * 서버 .env 에 키를 넣기 전에 배포돼도 안전하다는 근거다. 여기서 준 빈 값이 build.gradle 의 가짜 키보다 우선한다.
 *
 * 배경: docs/decisions.md D-031
 */
@SpringBootTest(properties = {"kakao.login.client-id=", "kakao.login.client-secret="})
class LoginDisabledTest {

    @Autowired WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void 키가_없으면_로그인만_꺼지고_나머지는_그대로() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loginAvailable").value(false))
                .andExpect(jsonPath("$.loggedIn").value(false));
        // 로그인 시작 주소 자체가 없다
        mvc.perform(get("/oauth2/authorization/kakao")).andExpect(status().isNotFound());
        // 공개 API 는 그대로 동작한다(400 = 컨트롤러의 입력 검사까지 도달했다는 뜻)
        mvc.perform(post("/api/v1/policies/match").with(request -> {
                            request.setRemoteAddr("198.51.100.20");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }
}
