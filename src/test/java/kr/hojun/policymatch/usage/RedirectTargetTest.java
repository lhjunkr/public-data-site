package kr.hojun.policymatch.usage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class RedirectTargetTest {

    @Test
    void 보통_주소는_그대로() {
        assertEquals(Optional.of("https://www.youthcenter.go.kr/a?b=1&c=%20d#top"),
                RedirectTarget.of("https://www.youthcenter.go.kr/a?b=1&c=%20d#top"));
        assertEquals(Optional.of("HTTP://EXAMPLE.GO.KR/"), RedirectTarget.of("HTTP://EXAMPLE.GO.KR/"));
        assertEquals(Optional.of("https://x.go.kr/a"), RedirectTarget.of("  https://x.go.kr/a \n"));
    }

    @Test
    void http_https_가_아니면_보내지_않는다() {
        assertTrue(RedirectTarget.of(null).isEmpty());
        assertTrue(RedirectTarget.of("").isEmpty());
        assertTrue(RedirectTarget.of("javascript:alert(1)").isEmpty());
        assertTrue(RedirectTarget.of("ftp://x.go.kr/a").isEmpty());
        assertTrue(RedirectTarget.of("//evil.example/a").isEmpty());
        assertTrue(RedirectTarget.of("https://").isEmpty());
        assertTrue(RedirectTarget.of("http:///path").isEmpty());
        assertTrue(RedirectTarget.of("www.youthcenter.go.kr").isEmpty());
    }

    @Test
    void 한글과_공백만_바꾸고_이미_바뀐_것은_두_번_바꾸지_않는다() {
        assertEquals(Optional.of("https://x.go.kr/%EA%B3%B5%EA%B3%A0?q=%EC%B2%AD%EB%85%84%20%EC%A0%95%EC%B1%85"),
                RedirectTarget.of("https://x.go.kr/공고?q=청년 정책"));
        assertEquals(Optional.of("https://x.go.kr/a%20b"), RedirectTarget.of("https://x.go.kr/a%20b"));
    }

    @Test
    void 줄바꿈으로_헤더를_끼워_넣을_수_없다() {
        String target = RedirectTarget.of("https://x.go.kr/a\r\nSet-Cookie: x=1").orElseThrow();
        assertFalse(target.contains("\r") || target.contains("\n"), target);
        assertEquals("https://x.go.kr/a%0D%0ASet-Cookie:%20x=1", target);
    }
}
