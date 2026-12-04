package kr.hojun.policymatch.member;

import static kr.hojun.policymatch.member.MemberTestSupport.from;
import static kr.hojun.policymatch.member.MemberTestSupport.insertPolicy;
import static kr.hojun.policymatch.member.MemberTestSupport.kakaoUser;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 로그인한 사용자의 즐겨찾기 API. 보안 필터를 모두 거친다(springSecurity()).
 * 각 테스트는 트랜잭션 안에서 돌고 끝나면 롤백된다(회원 · 정책 · 즐겨찾기가 남지 않는다).
 *
 * 배경: docs/decisions.md D-031
 */
@SpringBootTest
@Transactional
class MemberFavoritesApiTest {

    static final String NO = "9000000001";

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;
    @Autowired FavoriteStore favorites;

    MockMvc mvc;
    long p1;
    long p2;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        p1 = insertPolicy(jdbc, "T-FAV1", "T-FAV 청년 월세", "2099-12-31");
        p2 = insertPolicy(jdbc, "T-FAV2", "T-FAV 청년 전세", "2099-11-30");
    }

    @Test
    void 로그인_직후_합치면_브라우저_목록과_서버_목록의_합집합이_되고_없는_정책은_버린다() throws Exception {
        long memberId = members.ensure("kakao", NO);
        favorites.add(memberId, p2);   // 다른 기기에서 저장해 둔 것

        String body = "{\"policyIds\":[" + p1 + "," + p2 + ",999999999]}";
        mvc.perform(post("/api/v1/me/favorites/merge").with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.31"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.added").value(1))
                .andExpect(jsonPath("$.max").value(200))
                .andExpect(jsonPath("$.items.length()").value(2));

        // 같은 목록을 다시 합쳐도 늘지 않는다
        mvc.perform(post("/api/v1/me/favorites/merge").with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.31"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0))
                .andExpect(jsonPath("$.items.length()").value(2));
    }

    @Test
    void 저장하면_목록에_지금의_제목_분류_마감일이_브라우저_저장본과_같은_칸으로_나온다() throws Exception {
        members.ensure("kakao", NO);

        mvc.perform(put("/api/v1/me/favorites/" + p1).with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.32")))
                .andExpect(status().isNoContent());
        // 저장한 뒤 원본에서 제목 · 마감일이 바뀌어도 목록은 현재 값을 준다(브라우저 저장본만 쓸 때의 한계를 해결)
        jdbc.update("UPDATE policy SET title = 'T-FAV 청년 월세 (변경)', apply_end_date = '2099-10-31' WHERE id = ?", p1);

        mvc.perform(get("/api/v1/me/favorites").with(kakaoUser(NO)).with(from("198.51.100.32")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(p1))
                .andExpect(jsonPath("$.items[0].title").value("T-FAV 청년 월세 (변경)"))
                .andExpect(jsonPath("$.items[0].category").value("주거 · 전월세"))
                .andExpect(jsonPath("$.items[0].source").value("youth"))
                .andExpect(jsonPath("$.items[0].start").value("2026-01-01"))
                .andExpect(jsonPath("$.items[0].end").value("2099-10-31"))
                .andExpect(jsonPath("$.items[0].periodCheck").value(false))
                .andExpect(jsonPath("$.items[0].savedAt").isNumber());
    }

    @Test
    void 같은_정책을_두_번_저장해도_한_번이고_해제는_없어도_204() throws Exception {
        members.ensure("kakao", NO);
        for (int i = 0; i < 2; i++) {
            mvc.perform(put("/api/v1/me/favorites/" + p1).with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.33")))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(get("/api/v1/me/favorites").with(kakaoUser(NO)).with(from("198.51.100.33")))
                .andExpect(jsonPath("$.items.length()").value(1));

        mvc.perform(delete("/api/v1/me/favorites/" + p1).with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.33")))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/me/favorites/" + p1).with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.33")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/me/favorites").with(kakaoUser(NO)).with(from("198.51.100.33")))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void 없는_정책은_404_번호가_아니면_400_너무_많이_합치면_400() throws Exception {
        members.ensure("kakao", NO);
        mvc.perform(put("/api/v1/me/favorites/999999999").with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.34")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("없는 정책입니다."));
        mvc.perform(put("/api/v1/me/favorites/abc").with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.34")))
                .andExpect(status().isBadRequest());

        String many = LongStream.rangeClosed(1, MeFavoritesController.MERGE_LIMIT + 1)
                .mapToObj(Long::toString).collect(Collectors.joining(","));
        mvc.perform(post("/api/v1/me/favorites/merge").with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.34"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"policyIds\":[" + many + "]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 바꾸는_요청은_CSRF_토큰이_없으면_403() throws Exception {
        members.ensure("kakao", NO);
        mvc.perform(put("/api/v1/me/favorites/" + p1).with(kakaoUser(NO)).with(from("198.51.100.35")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/me/favorites/merge").with(kakaoUser(NO)).with(from("198.51.100.35"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"policyIds\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 비로그인은_401이고_세션을_만들지_않는다() throws Exception {
        var result = mvc.perform(get("/api/v1/me/favorites").with(from("198.51.100.36")))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertNull(result.getRequest().getSession(false));
    }

    @Test
    void 회원_줄이_없으면_다른_기기에서_탈퇴한_것이라_세션을_끊고_401() throws Exception {
        // 로그인 세션은 있는데 회원 행은 없다 = 다른 기기에서 탈퇴했다
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/api/v1/me/favorites").session(session).with(kakaoUser(NO)).with(from("198.51.100.37")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("회원 정보가 없습니다. 다시 로그인해 주세요."));
        assertTrue(session.isInvalid());
    }
}
