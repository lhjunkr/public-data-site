package kr.hojun.policymatch.match;

/**
 * 매칭 결과 캐시 상태 (12/17). 관리용 GET /api/v1/admin/match-cache 가 돌려준다.
 *
 * @param enabled    캐시를 쓰는가 (match.cache.enabled)
 * @param generation 앱이 뜬 뒤 캐시를 비운 횟수 = 정규화 완료 횟수
 * @param entries    지금 들어 있는 검색 결과 수 (근삿값)
 * @param policies   그 결과들에 담긴 정책 수 합계 (크기 상한 max-policies 와 비교하는 값)
 * @param hits       DB 없이 돌려준 검색 수 (앱이 뜬 뒤 누적)
 * @param misses     DB 를 읽은 검색 수 (앱이 뜬 뒤 누적)
 * @param hitRate    hits ÷ (hits + misses)
 */
public record MatchCacheStats(boolean enabled, long generation, long entries, long policies,
                              long hits, long misses, double hitRate) {}
