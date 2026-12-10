/***
 * MailService.java의 이메일 발송(D-61)을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 이메일 발송 기반(D-61) 테스트 작성
 * - JavaMailSender는 Mockito mock()으로 대체, AuthServiceTest.java와 같은 방식으로 필드에 직접 주입
 * - @Value로 주입되는 from 필드는 단위 테스트에서 값이 주입되지 않으므로 ReflectionTestUtils로 직접 설정
 * 작성이력
 * -2026-12-10: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.mail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentCaptor.forClass;

class MailServiceTest {

    private static final String FROM = "cinema@test.com";
    private static final String TO = "member@test.com";
    private static final String SUBJECT = "제목";
    private static final String TEXT = "본문 내용";

    private JavaMailSender mailSender;
    private MailService mailService;

    @BeforeEach
    void setUp() {

        mailSender = mock(JavaMailSender.class);
        mailService = new MailService(mailSender);
        ReflectionTestUtils.setField(mailService, "from", FROM);
    }

    @Test
    @DisplayName("정상 발송 시 mailSender.send()가 1번 호출되고, from · to · subject · text가 입력과 같음")
    void send_success_sendsMessageWithGivenFields() {

        mailService.send(TO, SUBJECT, TEXT);

        var captor = forClass(SimpleMailMessage.class);
        verify(mailSender, times(1)).send(captor.capture());

        SimpleMailMessage sent = captor.getValue();
        assertThat(sent.getFrom()).isEqualTo(FROM);
        assertThat(sent.getTo()).containsExactly(TO);
        assertThat(sent.getSubject()).isEqualTo(SUBJECT);
        assertThat(sent.getText()).isEqualTo(TEXT);
    }

    @Test
    @DisplayName("mailSender.send()가 MailSendException을 던지면 send()도 같은 예외를 그대로 던짐")
    void send_whenMailSenderFails_rethrowsSameException() {

        MailSendException mailSendException = new MailSendException("메일 서버 연결 실패");
        doThrow(mailSendException).when(mailSender).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> mailService.send(TO, SUBJECT, TEXT))
                .isSameAs(mailSendException);
    }
}
