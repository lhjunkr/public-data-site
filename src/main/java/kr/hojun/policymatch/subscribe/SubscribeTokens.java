package kr.hojun.policymatch.subscribe;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * 확인 · 수신거부 링크에 넣는 토큰.
 *
 *  - 생성: SecureRandom 32바이트(256비트) → URL 에 그대로 넣을 수 있는 Base64(URL-safe, '=' 없음) 43자.
 *    추측해서 맞힐 확률이 사실상 0 이므로, 이 토큰을 가진 사람 = 그 메일함을 열어 본 사람이다.
 *  - 저장: 확인 토큰은 SHA-256 해시(16진수 64자)만 DB 에 둔다. DB · 백업이 유출돼도 그 값으로는 링크를 만들 수 없다.
 *    토큰이 충분히 길고 무작위라 비밀번호처럼 느린 해시(bcrypt)를 쓸 필요가 없다(사전 공격이 불가능하다).
 *
 * 배경: docs/decisions.md D-032
 */
final class SubscribeTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** 토큰 형식. DB 를 조회하기 전에 이 형식이 아니면 바로 400. */
    static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

    private SubscribeTokens() {
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다", e);   // 모든 JDK 에 있어야 하는 알고리즘
        }
    }

    static boolean wellFormed(String token) {
        return token != null && FORMAT.matcher(token).matches();
    }
}
