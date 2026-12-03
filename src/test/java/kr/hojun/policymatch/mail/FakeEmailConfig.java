package kr.hojun.policymatch.mail;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 진짜 Resend 대신 가짜 발송기를 쓰는 테스트 설정 (D-032). 테스트 클래스에 @Import(FakeEmailConfig.class).
 * 여러 테스트 클래스가 같은 설정을 쓰면 스프링이 같은 테스트 컨텍스트를 다시 써서 빨라진다(클래스마다 안쪽 설정을 두면 컨텍스트가 따로 뜬다).
 * 가짜 발송기는 컨텍스트에 하나라 테스트마다 sent · fail 을 처음으로 돌려야 한다.
 */
@TestConfiguration
public class FakeEmailConfig {

    @Bean
    @Primary
    FakeEmailSender fakeEmailSender() {
        return new FakeEmailSender();
    }
}
