package kr.hojun.policymatch.mail;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 실제 Resend 대신 가짜 발송기를 쓰는 테스트 설정. 테스트 클래스에 {@code @Import(FakeEmailConfig.class)} 로 붙인다.
 * 여러 테스트 클래스가 같은 설정을 쓰면 스프링이 테스트 컨텍스트를 재사용해 빨라진다(클래스마다 내부 설정을 두면 컨텍스트가 따로 뜬다).
 * 가짜 발송기는 컨텍스트에 하나뿐이라 테스트마다 sent · fail 을 초기화해야 한다.
 */
@TestConfiguration
public class FakeEmailConfig {

    @Bean
    @Primary
    FakeEmailSender fakeEmailSender() {
        return new FakeEmailSender();
    }
}
