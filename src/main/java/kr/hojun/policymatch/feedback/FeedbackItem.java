package kr.hojun.policymatch.feedback;

/**
 * 관리용 목록의 의견 한 건.
 *
 * @param createdAt 받은 시각(한국 시간, "yyyy-MM-dd HH:mm"). 시간대 문제를 피하려고 DB 에서 문자열로 꺼낸다
 * @param email     답장용 이메일. 없거나 이미 지웠으면 null
 */
public record FeedbackItem(long id, String createdAt, String message, String email, String status) {}
