/***
 * MemberSignedUpEventListener.java의 가입 커밋 후 인증 코드 발송 처리를 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 가입 이벤트 리스너 테스트 작성
 * - EmailVerificationService는 Mockito mock()으로 대체, AuthServiceTest.java와 같은 방식으로 생성자에 직접 주입
 * 작성이력
 * -2026-12-15: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.MemberSignedUpEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class MemberSignedUpEventListenerTest {

    private static final String EMAIL = "test@test.com";

    private EmailVerificationService emailVerificationService;
    private MemberSignedUpEventListener memberSignedUpEventListener;

    @BeforeEach
    void setUp() {

        emailVerificationService = mock(EmailVerificationService.class);
        memberSignedUpEventListener = new MemberSignedUpEventListener(emailVerificationService);
    }

    @Test
    @DisplayName("가입 이벤트 처리 - emailVerificationService.sendCode()가 이벤트의 이메일로 1번 호출됨")
    void handle_success_callsSendCodeWithEventEmail() {

        memberSignedUpEventListener.handle(new MemberSignedUpEvent(EMAIL));

        verify(emailVerificationService, times(1)).sendCode(EMAIL);
    }

    @Test
    @DisplayName("가입 이벤트 처리 - sendCode()가 MailSendException을 던져도 handle()은 예외를 던지지 않음")
    void handle_whenSendCodeThrowsMailException_doesNotPropagate() {

        doThrow(new MailSendException("메일 서버 연결 실패")).when(emailVerificationService).sendCode(EMAIL);

        assertThatCode(() -> memberSignedUpEventListener.handle(new MemberSignedUpEvent(EMAIL)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("가입 이벤트 처리 - sendCode()가 MailException이 아닌 다른 RuntimeException을 던지면 그대로 전파됨")
    void handle_whenSendCodeThrowsOtherRuntimeException_propagates() {

        IllegalStateException illegalStateException = new IllegalStateException("예상치 못한 오류");
        doThrow(illegalStateException).when(emailVerificationService).sendCode(EMAIL);

        assertThatThrownBy(() -> memberSignedUpEventListener.handle(new MemberSignedUpEvent(EMAIL)))
                .isSameAs(illegalStateException);
    }
}
