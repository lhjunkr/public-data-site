package kr.hojun.policymatch.member;

import kr.hojun.policymatch.alert.AlertSender;
import kr.hojun.policymatch.auth.KakaoLogin;
import kr.hojun.policymatch.auth.KakaoUnlinkClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 회원 탈퇴. 탈퇴 즉시 회원 데이터를 파기한다.
 *
 * 순서가 중요하다: (1) DB 에서 회원 행을 지운다(즐겨찾기는 ON DELETE CASCADE 로 함께) → (2) 카카오 연결 끊기.
 * (2)가 실패해도(카카오 장애 · 어드민 키 문제) (1)은 이미 끝났으므로 우리 쪽 데이터는 남지 않는다. 실패는 디스코드로 알린다.
 * 알림 · 로그에는 회원번호를 넣지 않는다. 탈퇴한 사람의 번호를 다른 곳(디스코드 · 30일 보관 로그)에 남기지 않기 위해서다.
 * 연결이 남은 경우 이용자는 카카오계정의 '연결된 서비스 관리'에서 직접 끊을 수 있다(개인정보 처리방침 5항).
 *
 * 배경: docs/decisions.md D-031
 */
@Service
public class WithdrawalService {

    private static final Logger log = LoggerFactory.getLogger(WithdrawalService.class);

    public record Result(int deletedMembers, boolean kakaoUnlinked) {}

    private final MemberStore members;
    private final KakaoUnlinkClient unlink;
    private final AlertSender alert;

    public WithdrawalService(MemberStore members, KakaoUnlinkClient unlink, AlertSender alert) {
        this.members = members;
        this.unlink = unlink;
        this.alert = alert;
    }

    public Result withdraw(String provider, String providerUserId) {
        int deleted = members.find(provider, providerUserId).map(members::delete).orElse(0);
        log.info("회원 탈퇴 — 회원 줄 {}개 삭제", deleted);

        boolean unlinked = false;
        if (KakaoLogin.REGISTRATION_ID.equals(provider)) {
            try {
                unlinked = unlink.unlink(providerUserId);
                if (!unlinked) {
                    log.warn("카카오 어드민 키가 없어 연결 끊기를 건너뜀 (KAKAO_ADMIN_KEY)");
                }
            } catch (RuntimeException e) {
                log.warn("카카오 연결 끊기 실패: {}", e.getClass().getSimpleName());
                alert.send("[chajaga] 회원 탈퇴 중 카카오 연결 끊기가 실패했습니다. 우리 DB 의 회원 데이터는 삭제됐습니다. "
                        + "같은 일이 반복되면 어드민 키 · 카카오 상태를 확인하세요.");
            }
        }
        return new Result(deleted, unlinked);
    }
}
