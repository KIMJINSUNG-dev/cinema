/***
 * 통합 테스트 관련 MySQL 8.0 컨테이너 설정을 담당하는 클래스
 * (이 Configuration을 @Import한 테스트는 개발 DB(cinema)가 아닌 테스트 DB를 사용)
 * 작성이력
 * -2026-10-19: 파일 생성 및 작성
 * -2026-12-30: FakePaymentGateway를 @Primary @Bean으로 추가(7-3 ⑤ 결제 승인 테스트, D-63 결정 4 —
 *              모든 통합 테스트가 실제 PG를 호출하지 않고 같은 스프링 컨텍스트 · 컨테이너를 쓰게 함) [AI 초안]
 ***/
package com.cinema.backend;

import com.cinema.backend.domain.payment.gateway.FakePaymentGateway;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {

        return new MySQLContainer(DockerImageName.parse("mysql:8.0"));
    }

    // @Primary로 TossPaymentGateway(운영 빈)보다 우선 주입되어, 테스트에서 실제 PG를 호출하지 않는다
    @Bean
    @Primary
    FakePaymentGateway paymentGateway() {

        return new FakePaymentGateway();
    }
}
