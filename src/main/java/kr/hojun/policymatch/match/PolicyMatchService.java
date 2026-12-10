package kr.hojun.policymatch.match;

import java.util.List;
import kr.hojun.policymatch.job.JobStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 정책 매칭 요청을 처리한다: 입력 검증 → 결과 캐시 확인 → DB 매칭.
 *
 *  - 검증은 SQL 실행 전에 한다. 잘못된 값이 SQL 로 넘어가면 오류 없이 틀린 결과가 나올 수 있다
 *    (실제 사례: 문자열 "NULL" 이 0 으로 바뀌어 소득 조건이 '충족'으로 나옴).
 *  - 형식 검증(DB 안 씀)을 먼저 하고, 캐시에 같은 조건의 결과가 있으면 DB 를 부르지 않는다.
 *  - 시도 코드 존재 확인(DB 조회)은 캐시에 없을 때만 한다. 캐시에 있는 결과는 이미 이 확인을 통과했다.
 *
 * 배경: docs/decisions.md D-027 · D-041
 */
@Service
public class PolicyMatchService {

    /**
     * 서비스 대상은 만 18세 이상이다(D-041 규칙 1, 12/10 19 → 18). 알림 구독도 이 검증(validateConditions)을 그대로 쓴다.
     * 18 = Gemini API 약관의 하한. 온통청년 정책의 21.8%(873건)가 만 18세부터 받을 수 있다(docs/guide-pipeline.md 5-1).
     */
    static final int MIN_AGE = 18;
    static final int MAX_AGE = 120;
    static final String UNDER_AGE_MESSAGE = "찾아가는 만 " + MIN_AGE + "세 이상 청년 대상 서비스입니다.";

    private final PolicyMatchRepository repository;
    private final MatchResultCache cache;

    /** 캐시 없이 만든다. 스프링 없이 검증만 확인하는 단위 테스트용. */
    public PolicyMatchService(PolicyMatchRepository repository) {
        this(repository, MatchResultCache.disabled());
    }

    @Autowired
    public PolicyMatchService(PolicyMatchRepository repository, MatchResultCache cache) {
        this.repository = repository;
        this.cache = cache;
    }

    public MatchResponse match(MatchRequest request) {
        validateInput(request);
        List<MatchedPolicy> policies = cache.get(request.age(), request.sido(), request.income(), request.job(), () -> {
            requireKnownSido(request.sido());
            return repository.match(request.age(), request.sido(), request.income(), request.job());
        });
        return new MatchResponse(policies.size(), policies);
    }

    /** 정책 하나의 상세. 없거나 비활성이면 404. */
    public PolicyDetail detail(long id) {
        return repository.findDetail(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "정책을 찾을 수 없습니다: " + id));
    }

    /**
     * 조건 전체를 검증한다: 형식(DB 안 씀) + 시도 코드 존재 여부(DB 조회). 틀리면 400.
     * 알림 구독이 검색과 같은 규칙으로 조건을 받으려고 호출한다.
     */
    public void validateConditions(MatchRequest request) {
        validateInput(request);
        requireKnownSido(request.sido());
    }

    /** 형식만 검증한다. DB 를 쓰지 않는다. */
    void validateInput(MatchRequest request) {
        if (request == null) {
            throw badRequest("요청 본문이 비어 있습니다.");
        }
        if (request.age() == null) {
            throw badRequest("age 는 필수입니다.");
        }
        if (request.age() < MIN_AGE) {
            throw badRequest(UNDER_AGE_MESSAGE);
        }
        if (request.age() > MAX_AGE) {
            throw badRequest("age 는 " + MIN_AGE + "~" + MAX_AGE + " 사이여야 합니다.");
        }
        if (request.sido() == null || !request.sido().matches("\\d{2}")) {
            throw badRequest("sido 는 두 자리 숫자 코드여야 합니다. 예: \"11\"");
        }
        if (request.income() != null && request.income() < 0) {
            throw badRequest("income 은 0 이상이어야 합니다. (만원 단위)");
        }
        if (request.job() != null) {
            if (JobStatus.UNLIMITED_CODE.equals(request.job())) {
                throw badRequest("job 에 제한없음(" + JobStatus.UNLIMITED_CODE + ")은 쓸 수 없습니다. "
                        + "취업 상태로 거르지 않으려면 job 을 빼십시오.");
            }
            if (JobStatus.ofCode(request.job()).isEmpty()) {
                throw badRequest("존재하지 않는 취업 상태 코드입니다: " + request.job()
                        + ". 목록은 GET /api/v1/job-statuses");
            }
        }
    }

    /** 시도 코드가 region 테이블에 있는지 확인한다(DB 조회). */
    private void requireKnownSido(String sido) {
        if (!repository.sidoExists(sido)) {
            throw badRequest("존재하지 않는 시도 코드입니다: " + sido);
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
