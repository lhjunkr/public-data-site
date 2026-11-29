package kr.hojun.policymatch.batch;

import kr.hojun.policymatch.collect.Source;

/**
 * 검색용 표(policy 와 연결 표)가 바뀌었다는 알림 (12/17).
 *
 * PolicyBatch 가 정규화를 끝까지 마친 뒤(커밋 뒤) 낸다. 매칭 결과 캐시(MatchResultCache)가 이것을 받아 비운다.
 * 배치는 캐시를 모르고, 캐시는 배치를 부르지 않는다 — 바뀌었다는 사실만 주고받는다.
 *
 * @param source 바뀐 출처. 지금은 출처와 상관없이 캐시를 통째로 비운다(한 검색 결과에 여러 출처가 섞여 있다).
 */
public record PolicyDataChangedEvent(Source source) {}
