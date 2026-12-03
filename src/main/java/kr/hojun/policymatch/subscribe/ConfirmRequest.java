package kr.hojun.policymatch.subscribe;

/**
 * 구독 확인 본문 (D-032). 확인 페이지가 주소의 # 뒤(t=...)에서 읽은 토큰을 보낸다.
 *
 * @param token 확인 메일 링크에 있던 토큰 (43자)
 */
public record ConfirmRequest(String token) {}
