// 매칭 검색 부하 측정 (11/19 · D-027 근거). 동시 사용자(VU) 수만큼 쉬지 않고 검색을 반복한다.
// 실행 (맥, Docker): docker run --rm -i grafana/k6 run --vus 5 --duration 30s - < scripts/load-match.js
// 다른 주소: docker run --rm -i -e BASE_URL=http://localhost:8080 grafana/k6 run ... (앱 서버 안 등)
// VU 하나 = 검색 버튼을 쉬지 않고 누르는 사람 한 명. 같은 VU 는 연결을 재사용한다(브라우저와 같음).
//   scripts/measure.sh 는 요청마다 새로 연결하므로 한 번 측정값이 이것보다 연결 · 암호화(약 150ms)만큼 길다.
// 시나리오 (12/17 결과 캐시):
//   기본    — 모든 요청이 25세 · 서울 하나 (11/19 · 11/22 와 같은 시나리오). 캐시가 있으면 첫 요청 뒤 모두 적중한다.
//   mixed  — -e SCENARIO=mixed. 나이 19 ~ 39 × 시도 16 = 336가지 조건을 VU 마다 다른 자리에서 차례로 돈다.
//            순서가 정해져 있어 Before · After 가 같은 조건을 같은 순서로 보낸다. 처음 보는 조건이 많은 경우.
import http from 'k6/http';
import { check } from 'k6';

const URL = (__ENV.BASE_URL || 'https://chajaga.com') + '/api/v1/policies/match';
const BODY = JSON.stringify({ age: 25, sido: '11' }); // scripts/match-25-seoul.json 과 같은 조건
const MIXED = __ENV.SCENARIO === 'mixed';
const SIDOS = ['11', '12', '26', '27', '28', '30', '31', '36', '41', '43', '44', '47', '48', '50', '51', '52'];
const AGES = 21; // 19 ~ 39

function body() {
  if (!MIXED) {
    return BODY;
  }
  const i = ((__VU - 1) * 37 + __ITER) % (AGES * SIDOS.length);
  return JSON.stringify({ age: 19 + (i % AGES), sido: SIDOS[Math.floor(i / AGES)] });
}
const PARAMS = {
  headers: { 'Content-Type': 'application/json', 'Accept-Encoding': 'gzip, deflate, br' },
  timeout: '30s',
};

export const options = {
  discardResponseBodies: true, // 받기는 다 받되 내용을 보관하지 않는다(메모리 절약)
  summaryTrendStats: ['med', 'p(95)', 'max'],
};

export default function () {
  const res = http.post(URL, body(), PARAMS);
  check(res, { 'status 200': (r) => r.status === 200 });
}
