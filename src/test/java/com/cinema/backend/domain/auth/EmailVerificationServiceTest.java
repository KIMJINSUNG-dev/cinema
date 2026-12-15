/***
 * EmailVerificationService.java의 인증 코드 발송(D-61)을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 이메일 인증 코드 발송 테스트 작성
 * - RedisTemplate<String, String> · ValueOperations<String, String> · MailService는 Mockito mock()으로 대체,
 *   MailServiceTest.java와 같은 방식으로 생성자에 직접 주입
 * - @Value로 주입되는 codeTtlMinutes 필드는 단위 테스트에서 값이 주입되지 않으므로 ReflectionTestUtils로 직접 설정
 * - 인증 코드는 매번 무작위로 생성되므로 고정값과 비교하지 않고, Redis에 저장한 값과 메일 본문을 각각 ArgumentCaptor로
 *   캡처해 서로 대조함(코드 값 자체는 assert 대조에만 사용하고 로그 · 출력에는 남기지 않음)
 * 작성이력
 * -2026-12-15: 파일 생성 및 작성
 * -2026-12-15: EmailVerificationService의 memberRepository 필드 추가에 따라
 *              emailVerificationService 테스트 객체에도 memberRepository mock 추가 반영
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.global.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.MailSendException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {

    private static final String EMAIL = "test@test.com";
    private static final long CODE_TTL_MINUTES = 10L;
    private static final String SUBJECT = "[Cinema] 이메일 인증 코드";

    private RedisTemplate<String, String> redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private MailService mailService;
    private MemberRepository memberRepository;
    private EmailVerificationService emailVerificationService;

    @BeforeEach
    void setUp() {

        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        mailService = mock(MailService.class);
        memberRepository = mock(MemberRepository.class);

        emailVerificationService = new EmailVerificationService(redisTemplate, mailService, memberRepository);
        ReflectionTestUtils.setField(emailVerificationService, "codeTtlMinutes", CODE_TTL_MINUTES);
    }

    @Test
    @DisplayName("인증 코드 발송 - Redis에 \"email-verify:\" + 이메일 키로 숫자 6자리 코드가 TTL과 함께 1번 저장됨")
    void sendCode_success_storesSixDigitCodeInRedisWithTtl() {

        emailVerificationService.sendCode(EMAIL);

        var codeCaptor = forClass(String.class);
        verify(valueOperations, times(1))
                .set(eq("email-verify:" + EMAIL), codeCaptor.capture(), eq(Duration.ofMinutes(CODE_TTL_MINUTES)));

        assertThat(codeCaptor.getValue()).matches("\\d{6}");
    }

    @Test
    @DisplayName("인증 코드 발송 - 메일이 1번 발송되고, 본문에 Redis에 저장한 것과 같은 코드와 유효 시간(분)이 포함됨")
    void sendCode_success_sendsMailWithSameCodeAndTtlInText() {

        emailVerificationService.sendCode(EMAIL);

        var codeCaptor = forClass(String.class);
        verify(valueOperations, times(1)).set(eq("email-verify:" + EMAIL), codeCaptor.capture(), any(Duration.class));

        var textCaptor = forClass(String.class);
        verify(mailService, times(1)).send(eq(EMAIL), eq(SUBJECT), textCaptor.capture());

        assertThat(textCaptor.getValue()).contains(codeCaptor.getValue());
        assertThat(textCaptor.getValue()).contains(CODE_TTL_MINUTES + "분");
    }

    @Test
    @DisplayName("인증 코드 발송 - Redis 저장이 메일 발송보다 먼저 이뤄짐")
    void sendCode_success_storesInRedisBeforeSendingMail() {

        emailVerificationService.sendCode(EMAIL);

        InOrder order = inOrder(valueOperations, mailService);
        order.verify(valueOperations).set(eq("email-verify:" + EMAIL), anyString(), any(Duration.class));
        order.verify(mailService).send(eq(EMAIL), eq(SUBJECT), anyString());
    }

    @Test
    @DisplayName("인증 코드 발송 - 메일 발송이 MailSendException을 던지면 같은 예외를 그대로 던지고, Redis 저장은 이미 이뤄짐")
    void sendCode_whenMailServiceFails_rethrowsSameExceptionAfterStoringInRedis() {

        MailSendException mailSendException = new MailSendException("메일 서버 연결 실패");
        doThrow(mailSendException).when(mailService).send(eq(EMAIL), eq(SUBJECT), anyString());

        assertThatThrownBy(() -> emailVerificationService.sendCode(EMAIL))
                .isSameAs(mailSendException);

        verify(valueOperations, times(1)).set(eq("email-verify:" + EMAIL), anyString(), any(Duration.class));
    }
}
