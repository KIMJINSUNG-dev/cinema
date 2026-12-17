/***
 * PasswordResetMailSender.java의 비밀번호 재설정 코드 발송을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 비밀번호 재설정 코드 발송 테스트 작성
 * - RedisTemplate<String, String> · ValueOperations<String, String> · MailService는 Mockito mock()으로 대체,
 *   EmailVerificationServiceTest.java와 같은 방식으로 생성자에 직접 주입
 * - @Value로 주입되는 codeTtlMinutes 필드는 단위 테스트에서 값이 주입되지 않으므로 ReflectionTestUtils로 직접 설정
 * - set()이 Duration 오버로드로 호출되는지 명시적으로 검증함
 *   (ValueOperations.set(K, V, long)은 인자 3개로 Redis SETRANGE(지정 위치부터 덮어쓰기)를 호출하는 별개의
 *   오버로드라, 그 3인자 오버로드로 잘못 호출되지 않았는지도 함께 확인함. set(K, V, long, TimeUnit)은 만료
 *   시간을 설정하는 정상적인 SET EX 오버로드라 막을 대상이 아님)
 * - 인증 코드는 매번 무작위로 생성되므로 고정값과 비교하지 않고, Redis에 저장한 값과 메일 본문을 각각 ArgumentCaptor로
 *   캡처해 서로 대조함(코드 값 자체는 assert 대조에만 사용하고 로그 · 출력에는 남기지 않음)
 * 작성이력
 * -2026-12-17: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth;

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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetMailSenderTest {

    private static final String EMAIL = "test@test.com";
    private static final long CODE_TTL_MINUTES = 10L;
    private static final String SUBJECT = "[Cinema] 비밀번호 재설정 코드";

    // send()가 사용하는 Redis 키(PasswordResetMailSender.java의 buildXxxKey()와 같은 규칙)
    private static final String RESET_KEY = "pw-reset:" + EMAIL;
    private static final String RESET_FAIL_KEY = "pw-reset-fail:" + EMAIL;

    private RedisTemplate<String, String> redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private MailService mailService;
    private PasswordResetMailSender passwordResetMailSender;

    @BeforeEach
    void setUp() {

        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        mailService = mock(MailService.class);

        passwordResetMailSender = new PasswordResetMailSender(redisTemplate, mailService);
        ReflectionTestUtils.setField(passwordResetMailSender, "codeTtlMinutes", CODE_TTL_MINUTES);
    }

    @Test
    @DisplayName("코드 발송 - Redis에 \"pw-reset:\" + 이메일 키로 숫자 6자리 코드가 Duration 오버로드로 1번 저장됨")
    void send_success_storesSixDigitCodeInRedisUsingDurationOverload() {

        passwordResetMailSender.send(EMAIL);

        var codeCaptor = forClass(String.class);
        verify(valueOperations, times(1)).set(eq(RESET_KEY), codeCaptor.capture(), eq(Duration.ofMinutes(CODE_TTL_MINUTES)));

        assertThat(codeCaptor.getValue()).matches("\\d{6}");

        // set(K, V, long) 3인자 오버로드(SETRANGE로 호출됨)로 잘못 호출되지 않았는지 함께 확인
        verify(valueOperations, never()).set(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("코드 발송 - 실패 횟수 키가 1번 삭제됨")
    void send_success_deletesFailKeyOnce() {

        passwordResetMailSender.send(EMAIL);

        verify(redisTemplate, times(1)).delete(RESET_FAIL_KEY);
    }

    @Test
    @DisplayName("코드 발송 - 메일 본문에 Redis에 저장한 것과 같은 코드, \"10분\", \"무시\"가 포함됨")
    void send_success_sendsMailWithCodeAndTtlAndIgnoreNotice() {

        passwordResetMailSender.send(EMAIL);

        var codeCaptor = forClass(String.class);
        verify(valueOperations, times(1)).set(eq(RESET_KEY), codeCaptor.capture(), any(Duration.class));

        var textCaptor = forClass(String.class);
        verify(mailService, times(1)).send(eq(EMAIL), eq(SUBJECT), textCaptor.capture());

        assertThat(textCaptor.getValue()).contains(codeCaptor.getValue());
        assertThat(textCaptor.getValue()).contains(CODE_TTL_MINUTES + "분");
        assertThat(textCaptor.getValue()).contains("무시");
    }

    @Test
    @DisplayName("코드 발송 - Redis 저장 → 실패 횟수 키 삭제 → 메일 발송 순서로 이뤄짐")
    void send_success_storesCodeThenDeletesFailKeyThenSendsMail() {

        passwordResetMailSender.send(EMAIL);

        InOrder order = inOrder(valueOperations, redisTemplate, mailService);
        order.verify(valueOperations).set(eq(RESET_KEY), anyString(), any(Duration.class));
        order.verify(redisTemplate).delete(RESET_FAIL_KEY);
        order.verify(mailService).send(eq(EMAIL), eq(SUBJECT), anyString());
    }

    @Test
    @DisplayName("코드 발송 - 메일 발송이 MailSendException을 던져도 밖으로 예외를 전파하지 않음")
    void send_whenMailServiceFails_doesNotPropagateException() {

        doThrow(new MailSendException("메일 서버 연결 실패")).when(mailService).send(eq(EMAIL), eq(SUBJECT), anyString());

        assertThatCode(() -> passwordResetMailSender.send(EMAIL)).doesNotThrowAnyException();
    }
}
