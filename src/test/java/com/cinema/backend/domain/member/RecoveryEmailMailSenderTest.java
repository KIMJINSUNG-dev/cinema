/***
 * RecoveryEmailMailSender.java의 보조 이메일로 가입 이메일 찾기 메일 발송을 검증하는 단위 테스트(Spring · DB 없이 실행)를
 * 담당하는 클래스
 * [AI 초안] 가입 이메일 찾기 메일 발송 테스트 작성
 * - MailService는 Mockito mock()으로 대체, PasswordResetMailSenderTest.java와 같은 방식으로 생성자에 직접 주입
 * - @Async 메서드이지만 단위 테스트에서는 스프링 컨텍스트 없이 직접 호출하므로 동기적으로 실행됨
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member;

import com.cinema.backend.global.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class RecoveryEmailMailSenderTest {

    private static final String RECOVERY_EMAIL = "recovery@test.com";
    private static final String SUBJECT = "[Cinema] 가입 이메일 안내";

    private MailService mailService;
    private RecoveryEmailMailSender recoveryEmailMailSender;

    @BeforeEach
    void setUp() {

        mailService = mock(MailService.class);
        recoveryEmailMailSender = new RecoveryEmailMailSender(mailService);
    }

    @Test
    @DisplayName("가입 이메일 안내 발송 - 받는 사람이 보조 주소이고, 본문에 가입 이메일이 한 줄에 하나씩 포함됨(목록이 빈 문자열이 아님)")
    void sendRegisteredEmails_success_sendsMailToRecoveryEmailWithOneAddressPerLine() {

        List<String> memberEmails = List.of("a@test.com", "b@test.com");

        recoveryEmailMailSender.sendRegisteredEmails(RECOVERY_EMAIL, memberEmails);

        var textCaptor = forClass(String.class);
        verify(mailService, times(1)).send(eq(RECOVERY_EMAIL), eq(SUBJECT), textCaptor.capture());

        // String.join 실수(구분자 누락 등)로 목록이 빈 문자열이 되는 회귀를 방지하기 위해
        // 두 이메일이 각각 한 줄씩 그대로 포함되는지 확인
        assertThat(textCaptor.getValue()).contains(" - a@test.com\n - b@test.com");
    }

    @Test
    @DisplayName("가입 이메일 안내 발송 - 메일 발송이 MailSendException을 던져도 밖으로 예외를 전파하지 않음")
    void sendRegisteredEmails_whenMailServiceFails_doesNotPropagateException() {

        doThrow(new MailSendException("메일 서버 연결 실패"))
                .when(mailService).send(eq(RECOVERY_EMAIL), eq(SUBJECT), anyString());

        assertThatCode(() -> recoveryEmailMailSender.sendRegisteredEmails(RECOVERY_EMAIL, List.of("a@test.com")))
                .doesNotThrowAnyException();
    }
}
