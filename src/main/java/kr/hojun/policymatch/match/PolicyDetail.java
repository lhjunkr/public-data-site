package kr.hojun.policymatch.match;

/**
 * 정책 상세 한 건. 매칭 목록에서 뺀 긴 글을 정책 하나씩 따로 내준다.
 *
 * 배경: docs/decisions.md D-027
 *
 * @param supportContent 지원 내용 원문. 화면에서 "자세히"를 누르면 보여 준다
 */
public record PolicyDetail(long id, String title, String supportContent) {}
