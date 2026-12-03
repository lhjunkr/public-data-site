package kr.hojun.policymatch.match;

import java.util.List;
import kr.hojun.policymatch.job.JobStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 입력 검증 → (결과 캐시) → 매칭 실행.
 * 검증을 SQL 앞에서 하는 이유: 잘못된 값이 SQL 까지 가면 오류 없이 틀린 답이 나올 수 있다
 * (9/25 실측: 문자열 "NULL" 이 0 으로 바뀌어 '충족'이 나옴).
 *
 * 12/17 결과 캐시: 형식 검증(DB 를 쓰지 않음)을 먼저 하고, 캐시에 같은 조건의 결과가 있으면 DB 를 부르지 않는다.
 * 시도 코드가 실제로 있는지(DB 조회)는 캐시에 없을 때만 본다 — 캐시에 있는 결과는 이미 그 확인을 통과한 것이다.
 */
@Service
public class PolicyMatchService {

    static final int MIN_AGE = 0;
    static final int MAX_AGE = 120;

    private final PolicyMatchRepository repository;
    private final MatchResultCache cache;

    /** 캐시 없이. 스프링 없이 검증만 보는 단위 테스트가 쓴다. */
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

    /** 정책 하나의 상세 (D-027). 없거나 비활성이면 404 */
    public PolicyDetail detail(long id) {
        return repository.findDetail(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "정책을 찾을 수 없습니다: " + id));
    }

    /**
     * 조건 검증 전체 — 형식(DB 없음) + 시도 코드가 실제로 있는지(DB). 틀리면 400.
     * 알림 구독(D-032, 12/26)이 검색과 같은 규칙으로 조건을 받으려고 부른다.
     */
    public void validateConditions(MatchRequest request) {
        validateInput(request);
        requireKnownSido(request.sido());
    }

    /** 형식 검증. DB 를 쓰지 않는다. */
    void validateInput(MatchRequest request) {
        if (request == null) {
            throw badRequest("요청 본문이 비어 있습니다.");
        }
        if (request.age() == null) {
            throw badRequest("age 는 필수입니다.");
        }
        if (request.age() < MIN_AGE || request.age() > MAX_AGE) {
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

    /** 시도 코드가 region 표에 있는가 (DB 조회). */
    private void requireKnownSido(String sido) {
        if (!repository.sidoExists(sido)) {
            throw badRequest("존재하지 않는 시도 코드입니다: " + sido);
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
