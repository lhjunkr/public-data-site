package kr.hojun.policymatch.mail;

/**
 * 보낼 메일 한 통 (D-032). 받는 사람은 한 명뿐이다 — 여러 명을 한 통에 넣으면 서로의 주소가 보인다.
 *
 * @param to      받는 주소 1개
 * @param subject 제목
 * @param text    글자만 보이는 메일 앱용 본문
 * @param html    HTML 본문. 넣는 값은 미리 이스케이프해야 한다
 */
public record OutgoingEmail(String to, String subject, String text, String html) {}
