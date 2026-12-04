package kr.hojun.policymatch.member;

import static kr.hojun.policymatch.member.MemberTestSupport.insertPolicy;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import kr.hojun.policymatch.category.CategoryCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 즐겨찾기 상한(브라우저 저장본과 같은 200개). 여기서는 상한을 2로 줄여 시험한다. */
@SpringBootTest
@Transactional
class FavoriteStoreTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired NamedParameterJdbcTemplate named;
    @Autowired CategoryCatalog catalog;
    @Autowired MemberStore members;

    @Test
    void 상한을_넘으면_저장하지_않고_합칠_때는_앞에서부터_채운다() {
        FavoriteStore store = new FavoriteStore(named, catalog, 2);
        long memberId = members.ensure("kakao", "9000000005");
        long a = insertPolicy(jdbc, "T-FS1", "T-FS 1", "2099-12-31");
        long b = insertPolicy(jdbc, "T-FS2", "T-FS 2", "2099-12-31");
        long c = insertPolicy(jdbc, "T-FS3", "T-FS 3", "2099-12-31");

        assertEquals(FavoriteStore.AddResult.ADDED, store.add(memberId, a));
        assertEquals(FavoriteStore.AddResult.ALREADY, store.add(memberId, a));
        assertEquals(1, store.merge(memberId, List.of(b, c)));   // 남은 자리 1개 → b 만
        assertEquals(FavoriteStore.AddResult.FULL, store.add(memberId, c));
        assertEquals(2, store.count(memberId));
    }

    @Test
    void 같은_사람이_두_번_로그인해도_회원_줄은_하나다() {
        long first = members.ensure("kakao", "9000000006");
        long second = members.ensure("kakao", "9000000006");
        assertEquals(first, second);
        assertEquals(1, MemberTestSupport.count(jdbc,
                "SELECT COUNT(*) FROM member WHERE provider = 'kakao' AND provider_user_id = ?", "9000000006"));
    }
}
