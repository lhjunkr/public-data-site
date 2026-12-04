package kr.hojun.policymatch.match;

/**
 * 정책 하나의 외부 주소 두 개. 신청처 이동(/go/{id})이 쓴다.
 * 원본 값 그대로라 비어 있거나 http(s) 주소가 아닐 수 있다.
 *
 * @param applyUrl "신청하기" 주소
 * @param refUrl   "참고 링크" 주소
 */
public record PolicyLinks(String applyUrl, String refUrl) {}
