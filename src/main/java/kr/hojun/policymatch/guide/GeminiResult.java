package kr.hojun.policymatch.guide;

/**
 * Gemini 응답 1건. 토큰 수는 비용 계산(12/12 파일럿 · 12/28 관리자 비용)에 쓴다.
 *
 * @param text           모델이 쓴 글(응답 형식이 JSON 이면 JSON 글). 차단되면 빈 글
 * @param finishReason   STOP 이면 정상. MAX_TOKENS · SAFETY · RECITATION · BLOCKED:{이유} 등은 실패로 본다
 * @param promptTokens   입력 토큰(시스템 지시문 + 원문 + 스키마)
 * @param outputTokens   출력 토큰(생각 토큰 제외)
 * @param thoughtsTokens 생각 토큰. 출력 요금으로 청구된다
 * @param totalTokens    합계(응답 값 그대로)
 * @param modelVersion   실제로 응답한 모델 판
 * @param elapsedMs      요청부터 응답까지 걸린 시간
 */
public record GeminiResult(String text, String finishReason, int promptTokens, int outputTokens,
                           int thoughtsTokens, int totalTokens, String modelVersion, long elapsedMs) {

    public boolean stopped() {
        return "STOP".equals(finishReason);
    }

    /** 출력 요금이 붙는 토큰 = 출력 + 생각. */
    public int billedOutputTokens() {
        return outputTokens + thoughtsTokens;
    }
}
