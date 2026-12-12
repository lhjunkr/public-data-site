package kr.hojun.policymatch.guide;

/**
 * Gemini 호출 1건.
 *
 * @param model              모델 ID (예: gemini-3.1-flash-lite)
 * @param systemInstruction  시스템 지시문 = 공통 규칙 + 출처별 규칙 (GuidePrompts)
 * @param userText           정책 원문 글 (GuideInput)
 * @param responseSchemaJson 응답 JSON 스키마 (GuidePrompts.schemaJson)
 * @param thinkingLevel      MINIMAL · LOW · MEDIUM · HIGH, 비우면 모델 기본값
 * @param maxOutputTokens    출력 상한(생각 토큰 포함). 넘으면 finishReason = MAX_TOKENS 로 실패 처리
 */
public record GeminiRequest(String model, String systemInstruction, String userText,
                            String responseSchemaJson, String thinkingLevel, int maxOutputTokens) {
}
