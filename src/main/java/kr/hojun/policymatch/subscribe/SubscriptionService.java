package kr.hojun.policymatch.subscribe;

import java.util.Locale;
import java.util.regex.Pattern;
import kr.hojun.policymatch.alert.AlertSender;
import kr.hojun.policymatch.mail.EmailSendException;
import kr.hojun.policymatch.mail.EmailSender;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.PolicyMatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 알림 구독 신청 · 확인 · 수신거부. 이중 확인(double opt-in) 방식이다.
 *
 *   신청 → PENDING 저장 + 확인 메일 → (메일함 주인이) 확인 페이지에서 버튼 클릭 → ACTIVE
 *
 * 남의 주소를 적어도 그 메일함을 열 수 없으면 구독이 켜지지 않는다. 그 사람에게 가는 것은 확인 메일 1통뿐이고,
 * 같은 주소로는 10분에 1통, 같은 IP 에서는 10분에 3번, 전체는 하루 상한까지만 보낸다.
 *
 * 응답은 '보냈음 / 최근에 이미 보냄 / 자동 입력으로 보임'을 구별하지 않는다(항상 같은 202 문구).
 * 어떤 주소가 이미 등록돼 있는지 신청 결과로 알아낼 수 없게 하기 위해서다.
 *
 * 배경: docs/decisions.md D-032
 */
@Service
public class SubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);

    /** 만 14세 미만은 법정대리인 동의가 필요하므로 받지 않는다(개인정보 처리방침 6항). */
    static final int MIN_AGE = 14;
    static final int MAX_EMAIL = 254;

    /**
     * 이메일 주소 형식. 일부러 좁게 잡는다. 쉼표 · 세미콜론 · 꺾쇠 · 따옴표 · 공백 · 줄바꿈이 들어가면 받는 사람이 여럿으로
     * 해석되거나 메일 헤더가 끼어들 수 있기 때문이다. 대신 한글 등 영문 외 글자가 든 주소는 받지 못한다.
     */
    private static final Pattern EMAIL = Pattern.compile(
            "^[A-Za-z0-9._%+'-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$");

    private final SubscriptionStore store;
    private final PolicyMatchService matchService;
    private final EmailSender sender;
    private final ConfirmEmail confirmEmail;
    private final SubscribeRateLimiter subscribeLimiter;
    private final ConfirmRateLimiter confirmLimiter;
    private final AlertSender alert;
    private final int dailyLimit;

    public SubscriptionService(SubscriptionStore store, PolicyMatchService matchService, EmailSender sender,
                               ConfirmEmail confirmEmail, SubscribeRateLimiter subscribeLimiter,
                               ConfirmRateLimiter confirmLimiter, AlertSender alert,
                               @Value("${subscribe.daily-confirm-limit:50}") int dailyLimit) {
        this.store = store;
        this.matchService = matchService;
        this.sender = sender;
        this.confirmEmail = confirmEmail;
        this.subscribeLimiter = subscribeLimiter;
        this.confirmLimiter = confirmLimiter;
        this.alert = alert;
        this.dailyLimit = dailyLimit;
    }

    /** 메일 발송 설정이 있어 구독을 받을 수 있는지. false 면 화면이 '알림 받기' 버튼을 숨긴다. */
    public boolean available() {
        return sender.enabled();
    }

    /**
     * 신청을 받는다. 입력이 틀리면 400, 한도를 넘으면 429, 발송 설정이 없거나 메일을 보내지 못하면 503.
     *
     * @param clientIp 요청 제한용. 저장하지 않는다
     * @return 처리 결과(응답 문구는 어느 경우든 같다. 테스트 · 로그용)
     */
    public SubscribeOutcome subscribe(SubscribeRequest request, String clientIp) {
        if (!sender.enabled()) {
            throw status(HttpStatus.SERVICE_UNAVAILABLE, "알림 구독은 아직 준비 중입니다.");
        }
        if (request == null) {
            throw status(HttpStatus.BAD_REQUEST, "요청 본문이 비어 있습니다.");
        }
        if (request.website() != null && !request.website().isBlank()) {
            return SubscribeOutcome.SKIPPED_BOT;   // 오류로 알려 주면 피하는 법을 가르치는 셈이라 성공처럼 응답한다
        }

        String email = normalizeEmail(request.email());
        if (email.isEmpty()) {
            throw status(HttpStatus.BAD_REQUEST, "받을 이메일 주소를 입력해 주세요.");
        }
        if (email.length() > MAX_EMAIL || !EMAIL.matcher(email).matches()) {
            throw status(HttpStatus.BAD_REQUEST, "이메일 주소 형식이 올바르지 않습니다.");
        }
        if (!Boolean.TRUE.equals(request.consent())) {
            throw status(HttpStatus.BAD_REQUEST, "알림을 받으려면 개인정보 수집 · 이용에 동의해 주세요.");
        }

        MatchRequest conditions = new MatchRequest(request.age(), request.sido(), request.income(), request.job());
        matchService.validateConditions(conditions);   // 검색과 같은 규칙(나이 범위 · 시도 코드 · 취업 상태 코드). 틀리면 400
        if (conditions.age() < MIN_AGE) {
            throw status(HttpStatus.BAD_REQUEST, "만 14세 미만은 알림을 구독할 수 없습니다.");
        }

        if (!subscribeLimiter.tryAcquire(clientIp)) {
            throw status(HttpStatus.TOO_MANY_REQUESTS,
                    "잠시 후 다시 신청해 주세요. 10분에 " + SubscribeRateLimiter.MAX_PER_WINDOW + "번까지 신청할 수 있습니다.");
        }
        if (store.sentRecently(email)) {
            return SubscribeOutcome.SKIPPED_RECENT;   // 같은 주소로 확인 메일을 연달아 보내지 못하게 막는다
        }
        if (store.countSentToday() >= dailyLimit) {
            throw status(HttpStatus.TOO_MANY_REQUESTS, "오늘은 신청을 더 받을 수 없습니다. 내일 다시 신청해 주세요.");
        }

        String token = SubscribeTokens.newToken();
        store.savePending(email, conditions, SubscribeTokens.sha256Hex(token));
        try {
            sender.send(confirmEmail.build(email, token, conditions));
        } catch (EmailSendException e) {
            // 메일이 가지 않은 신청은 남기지 않는다. 로그에는 상태 코드 · 오류 종류만 남긴다(주소 · 토큰은 남기지 않는다)
            store.deletePending(email);
            log.warn("구독 확인 메일 발송 실패 — {}", e.getMessage());
            alert.send("[chajaga] 구독 확인 메일 발송 실패 — " + e.getMessage());
            throw status(HttpStatus.SERVICE_UNAVAILABLE, "확인 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.");
        }
        log.info("구독 확인 메일 발송");
        return SubscribeOutcome.SENT;
    }

    /**
     * 확인 링크의 토큰으로 구독을 켠다. 토큰 형식이 틀리면 400, 한도를 넘으면 429.
     * 찾지 못함 · 만료는 예외 대신 결과로 돌려준다. 만료된 신청을 지운 것이 예외 때문에 롤백되지 않게 하기 위해서다.
     */
    @Transactional
    public ConfirmOutcome confirm(String token, String clientIp) {
        if (!confirmLimiter.tryAcquire(clientIp)) {
            throw status(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 시도해 주세요.");
        }
        if (!SubscribeTokens.wellFormed(token)) {
            throw status(HttpStatus.BAD_REQUEST, "링크가 올바르지 않습니다. 메일의 링크를 다시 열어 주세요.");
        }
        var row = store.lockPending(SubscribeTokens.sha256Hex(token)).orElse(null);
        if (row == null) {
            return ConfirmOutcome.NOT_FOUND;   // 이미 확인함 · 새 신청으로 바뀐 이전 링크 · 지워진 신청
        }
        if (row.expired()) {
            store.deleteById(row.id());
            return ConfirmOutcome.EXPIRED;
        }
        store.activate(row, SubscribeTokens.newToken());
        log.info("구독 확인");
        return ConfirmOutcome.CONFIRMED;
    }

    /**
     * 수신거부. 토큰의 주소에 해당하는 행을 모두 지운다(해지 즉시 파기, 개인정보 처리방침 2항).
     * 토큰 형식이 틀리면 400. 지운 행이 있으면 true, 없으면(이미 해지됨) false 이고, 둘 다 성공으로 응답한다(다시 눌러도 같은 결과).
     * IP 요청 제한을 두지 않는 이유: Gmail 같은 메일 앱의 '구독 취소'는 그 회사 서버에서 POST 가 오므로 많은 사람의 해지가
     * 몇 개 IP 로 몰린다. 제한에 걸리면 해지가 실패하는데, 해지는 실패하면 안 되는 요청이다. 토큰이 256비트라 추측도 불가능하다.
     */
    @Transactional
    public boolean unsubscribe(String token) {
        if (!SubscribeTokens.wellFormed(token)) {
            throw status(HttpStatus.BAD_REQUEST, "링크가 올바르지 않습니다. 메일의 수신거부 링크를 다시 열어 주세요.");
        }
        int removed = store.unsubscribe(token);
        if (removed > 0) {
            log.info("구독 해지");
        }
        return removed > 0;
    }

    /** 앞뒤 공백을 빼고 소문자로 바꾼다. 대부분의 메일 서비스가 대소문자를 가리지 않으므로 같은 주소를 한 행으로 모은다. */
    static String normalizeEmail(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException status(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    public enum SubscribeOutcome { SENT, SKIPPED_RECENT, SKIPPED_BOT }

    public enum ConfirmOutcome { CONFIRMED, NOT_FOUND, EXPIRED }
}
