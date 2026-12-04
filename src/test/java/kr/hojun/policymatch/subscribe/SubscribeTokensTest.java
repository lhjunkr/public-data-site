package kr.hojun.policymatch.subscribe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 확인 · 수신거부 토큰. (D-032) */
class SubscribeTokensTest {

    @Test
    void 토큰은_URL에_그대로_넣을_수_있는_43자이고_매번_다르다() {
        String a = SubscribeTokens.newToken();
        String b = SubscribeTokens.newToken();

        assertEquals(43, a.length());
        assertTrue(a.matches("[A-Za-z0-9_-]{43}"), a);
        assertTrue(SubscribeTokens.wellFormed(a));
        assertNotEquals(a, b);
    }

    @Test
    void 해시는_16진수_64자이고_같은_토큰이면_같다() {
        String token = SubscribeTokens.newToken();

        String hash = SubscribeTokens.sha256Hex(token);

        assertTrue(hash.matches("[0-9a-f]{64}"), hash);
        assertEquals(hash, SubscribeTokens.sha256Hex(token));
        assertNotEquals(hash, SubscribeTokens.sha256Hex(SubscribeTokens.newToken()));
        // 알려진 값으로 알고리즘 확인: SHA-256("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SubscribeTokens.sha256Hex("abc"));
    }

    @Test
    void 모양이_틀린_토큰은_DB를_찾기_전에_거른다() {
        assertFalse(SubscribeTokens.wellFormed(null));
        assertFalse(SubscribeTokens.wellFormed(""));
        assertFalse(SubscribeTokens.wellFormed("a".repeat(42)));
        assertFalse(SubscribeTokens.wellFormed("a".repeat(44)));
        assertFalse(SubscribeTokens.wellFormed("a".repeat(42) + "="));
        assertFalse(SubscribeTokens.wellFormed("' OR 1=1 --" + "a".repeat(32)));
    }
}
