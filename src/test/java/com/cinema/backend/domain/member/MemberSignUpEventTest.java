/***
 * MemberService.java의 가입(signUp) 시 MemberSignedUpEvent 발행(D-61)을 검증하는 통합 테스트를 담당하는 클래스
 * [AI 초안] 가입 이벤트 발행(D-61) 테스트 작성
 * - MemberNormalizationTest.java와 같은 방식(@Import(TestcontainersConfiguration.class) · @SpringBootTest · @Transactional)
 * - @RecordApplicationEvents로 트랜잭션 내에서 발행된 이벤트를 기록하고, 테스트 메서드 매개변수로 주입받은 ApplicationEvents로 검증함
 * - MemberSignedUpEventListener는 @TransactionalEventListener(AFTER_COMMIT) + @Async이고, 테스트 트랜잭션은 커밋 없이
 *   롤백되므로 이 테스트는 이벤트가 "발행"되는지만 검증함. 커밋 후 비동기로 실제 메일 발송까지 이어지는지는 통합 테스트로
 *   만들지 않고 수동으로 확인함(개발자 요청)
 * 작성이력
 * -2026-12-15: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member;

import com.cinema.backend.TestcontainersConfiguration;
import com.cinema.backend.domain.member.dto.MemberResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class MemberSignUpEventTest {

    // D-60 비밀번호 규칙(8~64자 + 영문 · 숫자 · 특수문자 중 2종류 이상)을 지키는 값
    // createMember()는 이 규칙을 검사하지 않지만, 실제 가입 흐름의 의도에 맞추기 위해 규칙을 지키는 값을 사용함
    private static final String PASSWORD = "Password1!";

    @Autowired
    private MemberService memberService;

    @Test
    @DisplayName("가입(signUp) - MemberSignedUpEvent가 정확히 1개 발행되고, email은 정규화된 값으로 담긴다")
    void signUp_success_publishesMemberSignedUpEventWithNormalizedEmail(ApplicationEvents events) {

        MemberResponse response = memberService.signUp(" TEST@Test.com ", PASSWORD, "nick1");

        assertThat(response.getEmail()).isEqualTo("test@test.com");
        assertThat(events.stream(MemberSignedUpEvent.class)).hasSize(1);
        assertThat(events.stream(MemberSignedUpEvent.class).findFirst().orElseThrow().email())
                .isEqualTo("test@test.com");
    }

    @Test
    @DisplayName("일반 생성(createMember) - MemberSignedUpEvent가 발행되지 않는다")
    void createMember_success_doesNotPublishMemberSignedUpEvent(ApplicationEvents events) {

        memberService.createMember("test@test.com", PASSWORD, "nick1");

        assertThat(events.stream(MemberSignedUpEvent.class)).isEmpty();
    }
}
