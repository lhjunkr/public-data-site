package kr.hojun.policymatch.member;

import static kr.hojun.policymatch.member.MemberTestSupport.count;
import static kr.hojun.policymatch.member.MemberTestSupport.insertPolicy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import kr.hojun.policymatch.alert.FakeAlertSender;
import kr.hojun.policymatch.auth.KakaoUnlinkClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

/** 탈퇴 순서: 우리 데이터 삭제가 먼저, 카카오 연결 끊기는 그다음. 끊기가 실패해도 데이터는 남지 않는다. */
@SpringBootTest
@Transactional
class WithdrawalServiceTest {

    static final String NO = "9000000004";

    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;
    @Autowired FavoriteStore favorites;

    /** 연결 끊기를 흉내 낸다. fail 이면 카카오 오류처럼 예외를 던진다. */
    private static KakaoUnlinkClient fakeUnlink(boolean fail) {
        return new KakaoUnlinkClient("test-admin-key", "http://127.0.0.1:1/unused") {
            @Override
            public boolean unlink(String memberNo) {
                if (fail) {
                    throw new RestClientException("401 Unauthorized");
                }
                return true;
            }
        };
    }

    @Test
    void 연결_끊기가_실패해도_회원_데이터는_지우고_번호_없이_알린다() {
        long memberId = members.ensure("kakao", NO);
        favorites.add(memberId, insertPolicy(jdbc, "T-WS1", "T-WS 1", "2099-12-31"));
        FakeAlertSender alert = new FakeAlertSender();

        WithdrawalService.Result result = new WithdrawalService(members, fakeUnlink(true), alert).withdraw("kakao", NO);

        assertEquals(1, result.deletedMembers());
        assertFalse(result.kakaoUnlinked());
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member WHERE provider_user_id = ?", NO));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member_favorite WHERE member_id = ?", memberId));
        assertEquals(1, alert.sent.size());
        assertFalse(alert.sent.get(0).contains(NO), "알림에 회원번호를 넣지 않는다");
    }

    @Test
    void 연결을_끊으면_알림이_없다() {
        members.ensure("kakao", NO);
        FakeAlertSender alert = new FakeAlertSender();

        WithdrawalService.Result result = new WithdrawalService(members, fakeUnlink(false), alert).withdraw("kakao", NO);

        assertEquals(1, result.deletedMembers());
        assertTrue(result.kakaoUnlinked());
        assertTrue(alert.sent.isEmpty());
    }
}
