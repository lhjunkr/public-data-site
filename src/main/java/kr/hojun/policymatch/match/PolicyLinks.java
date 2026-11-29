package kr.hojun.policymatch.match;

/**
 * 정책 하나의 바깥 주소 두 개 (12/19 /go/{id}). 원본 값 그대로이며 비어 있거나 http(s) 가 아닐 수 있다.
 *
 * @param applyUrl "신청하기" 주소
 * @param refUrl   "참고 링크" 주소
 */
public record PolicyLinks(String applyUrl, String refUrl) {}
