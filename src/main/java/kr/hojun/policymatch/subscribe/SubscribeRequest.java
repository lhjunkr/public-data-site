package kr.hojun.policymatch.subscribe;

/**
 * 알림 구독 신청 요청 본문. 조건 4개는 매칭 요청(MatchRequest)과 같은 이름 · 같은 규칙이다.
 * 화면은 입력 폼의 값이 아니라 지금 화면에 결과가 나와 있는 검색 조건을 보낸다.
 *
 * @param email   받을 주소(필수)
 * @param age     나이(필수, 18~120 — 만 18세 이상, D-041 규칙 1)
 * @param sido    시도 코드 2자리(필수)
 * @param income  연소득, 만원 단위(선택)
 * @param job     취업 상태 코드(선택)
 * @param consent 개인정보 수집 · 이용 동의. true 여야 받는다
 * @param website 화면에 보이지 않는 함정 칸(허니팟). 사람은 비워 두고, 칸을 모두 채우는 자동 입력 프로그램만 값을 넣는다
 */
public record SubscribeRequest(String email, Integer age, String sido, Long income, String job,
                               Boolean consent, String website) {}
