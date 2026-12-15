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
 * -2026-12-15: 인증 코드 확인(confirm) · 재전송(resendCode) 테스트 추가 [AI 초안]
 *              - Member는 AuthServiceTest.java와 같이 mock()으로 대체함(Member의 기본 생성자는 protected라
 *                다른 패키지인 이 테스트에서 직접 new 할 수 없음)
 *              - mock은 생성자 · 필드 초기값이 실행되지 않아 emailVerified가 실제 기본값(false)이 아닌 null이 되므로,
 *                memberWithEmail()에서 getEmailVerified()를 when(...).thenReturn()으로 직접 스텁함
 *              - 인증 성공 시 member.getEmailVerified()가 true로 바뀌는지 대신, updateEmailVerified(true)가
 *                호출됐는지를 verify()로 검증함(mock이라 실제 호출돼도 내부 상태는 바뀌지 않음).
 *                나머지 실패 · 409 · 대기 시간 경로에는 updateEmailVerified()가 호출되지 않음을 verify(never())로 확인함
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.global.exception.ConflictException;
import com.cinema.backend.global.exception.TooManyRequestsException;
import com.cinema.backend.global.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.MailSendException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {

    private static final String EMAIL = "test@test.com";
    private static final long CODE_TTL_MINUTES = 10L;
    private static final String SUBJECT = "[Cinema] 이메일 인증 코드";

    // confirm() · resendCode()가 사용하는 Redis 키(EmailVerificationService.java의 buildXxxKey()와 같은 규칙)
    private static final String CODE_KEY = "email-verify:" + EMAIL;
    private static final String FAIL_KEY = "email-verify-fail:" + EMAIL;
    private static final String RESEND_KEY = "email-verify-resend:" + EMAIL;

    private static final String STORED_CODE = "654321";
    private static final String WRONG_CODE = "111111";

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

    // mock은 생성자 · 필드 초기값이 실행되지 않으므로, 각 테스트가 가정하는 인증 상태(emailVerified)를
    // 매개변수로 받아 getEmailVerified()에 명시적으로 스텁함
    private Member memberWithEmail(String email, Boolean emailVerified) {

        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn(email);
        when(member.getEmailVerified()).thenReturn(emailVerified);
        return member;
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

    // ===== confirm() =====

    @Test
    @DisplayName("인증 코드 확인 - 회원이 없으면 IllegalArgumentException, Redis에 접근하지 않음")
    void confirm_memberNotFound_rejectedWithoutRedisAccess() {

        when(memberRepository.findByEmail(EMAIL)).thenReturn(null);

        assertThatThrownBy(() -> emailVerificationService.confirm(EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("존재하지 않는 회원입니다.");

        verifyNoInteractions(valueOperations);
        verify(redisTemplate, never()).delete(anyString());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("인증 코드 확인 - 이미 인증된 회원이면 ConflictException, Redis 조회 · 증가 없음")
    void confirm_alreadyVerified_rejectedWithoutRedisAccess() {

        Member member = memberWithEmail(EMAIL, true);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);

        assertThatThrownBy(() -> emailVerificationService.confirm(EMAIL, WRONG_CODE))
                .isInstanceOf(ConflictException.class)
                .hasMessage("이미 인증된 이메일입니다.");

        verifyNoInteractions(valueOperations);
        verify(redisTemplate, never()).delete(anyString());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
        verify(member, never()).updateEmailVerified(any());
    }

    @Test
    @DisplayName("인증 코드 확인 - Redis에 저장된 코드가 없으면 만료 문구의 IllegalArgumentException")
    void confirm_noStoredCode_rejectedWithExpiredMessage() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.get(CODE_KEY)).thenReturn(null);

        assertThatThrownBy(() -> emailVerificationService.confirm(EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 만료되었습니다. 코드를 다시 받아 주세요.");

        verify(valueOperations, never()).increment(anyString());
        verify(member, never()).updateEmailVerified(any());
    }

    @Test
    @DisplayName("인증 코드 확인 - 틀린 코드, 첫 실패(1)면 실패 횟수 키에 TTL을 걸고 올바르지 않음 문구의 IllegalArgumentException")
    void confirm_wrongCodeFirstFailure_expiresFailKeyAndRejects() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.get(CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(FAIL_KEY)).thenReturn(1L);

        assertThatThrownBy(() -> emailVerificationService.confirm(EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않습니다.");

        verify(redisTemplate, times(1)).expire(FAIL_KEY, Duration.ofMinutes(CODE_TTL_MINUTES));
        verify(member, never()).updateEmailVerified(any());
    }

    @ParameterizedTest(name = "실패 횟수 {0}")
    @ValueSource(longs = {2L, 3L, 4L})
    @DisplayName("인증 코드 확인 - 틀린 코드, 실패 횟수 2~4면 실패 횟수 키에 TTL을 걸지 않고 올바르지 않음 문구의 IllegalArgumentException")
    void confirm_wrongCodeMiddleFailureCount_doesNotExpireFailKeyAndRejects(long failCount) {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.get(CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(FAIL_KEY)).thenReturn(failCount);

        assertThatThrownBy(() -> emailVerificationService.confirm(EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않습니다.");

        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
        verify(member, never()).updateEmailVerified(any());
    }

    @Test
    @DisplayName("인증 코드 확인 - 틀린 코드, 실패 횟수 5(최대)면 코드 키 · 실패 횟수 키를 삭제하고 TooManyRequestsException")
    void confirm_wrongCodeMaxAttemptsReached_deletesKeysAndRejects() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.get(CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(FAIL_KEY)).thenReturn(5L);

        assertThatThrownBy(() -> emailVerificationService.confirm(EMAIL, WRONG_CODE))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("인증 시도 횟수를 초과했습니다. 코드를 다시 받아 주세요.");

        verify(redisTemplate, times(1)).delete(CODE_KEY);
        verify(redisTemplate, times(1)).delete(FAIL_KEY);
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
        verify(member, never()).updateEmailVerified(any());
    }

    @Test
    @DisplayName("인증 코드 확인 - 맞는 코드면 updateEmailVerified(true)가 1번 호출되고, 코드 키 · 실패 횟수 키를 삭제하며, 실패 횟수 증가는 없음")
    void confirm_correctCode_marksVerifiedAndDeletesKeysWithoutIncrement() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.get(CODE_KEY)).thenReturn(STORED_CODE);

        emailVerificationService.confirm(EMAIL, STORED_CODE);

        verify(member, times(1)).updateEmailVerified(true);
        verify(valueOperations, never()).increment(anyString());
        verify(redisTemplate, times(1)).delete(CODE_KEY);
        verify(redisTemplate, times(1)).delete(FAIL_KEY);
    }

    // ===== resendCode() =====

    @Test
    @DisplayName("인증 코드 재전송 - 회원이 없으면 IllegalArgumentException, Redis에 접근하지 않음")
    void resendCode_memberNotFound_rejectedWithoutRedisAccess() {

        when(memberRepository.findByEmail(EMAIL)).thenReturn(null);

        assertThatThrownBy(() -> emailVerificationService.resendCode(EMAIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("존재하지 않는 회원입니다.");

        verifyNoInteractions(valueOperations);
        verifyNoInteractions(mailService);
    }

    @Test
    @DisplayName("인증 코드 재전송 - 이미 인증된 회원이면 ConflictException, setIfAbsent 호출 없음, 메일 발송 없음")
    void resendCode_alreadyVerified_rejectedWithoutSetIfAbsentOrMail() {

        Member member = memberWithEmail(EMAIL, true);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);

        assertThatThrownBy(() -> emailVerificationService.resendCode(EMAIL))
                .isInstanceOf(ConflictException.class)
                .hasMessage("이미 인증된 이메일입니다.");

        verify(valueOperations, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verifyNoInteractions(mailService);
        verify(member, never()).updateEmailVerified(any());
    }

    @Test
    @DisplayName("인증 코드 재전송 - 대기 시간 중(남은 시간 42초)이면 \"42초 후 다시 시도해 주세요.\" 문구의 TooManyRequestsException, 메일 발송 없음")
    void resendCode_cooldownActiveWithPositiveExpire_rejectedWithSecondsMessage() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.setIfAbsent(eq(RESEND_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(redisTemplate.getExpire(RESEND_KEY)).thenReturn(42L);

        assertThatThrownBy(() -> emailVerificationService.resendCode(EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("42초 후 다시 시도해 주세요.");

        verifyNoInteractions(mailService);
        verify(member, never()).updateEmailVerified(any());
    }

    // getExpire()가 음수 · 0 · null이면(키가 이미 만료되었거나 조회할 수 없는 경우) 남은 시간을 알 수 없으므로
    // 초 단위 문구 대신 일반 문구로 응답해야 함(EmailVerificationService.resendCode() 참고)
    private static Stream<Long> nonPositiveOrNullExpireSeconds() {

        return Stream.of(null, -2L, 0L);
    }

    @ParameterizedTest(name = "getExpire() = {0}")
    @MethodSource("nonPositiveOrNullExpireSeconds")
    @DisplayName("인증 코드 재전송 - 남은 시간이 0 이하 또는 null이면 \"잠시 후 다시 시도해 주세요.\" 문구의 TooManyRequestsException")
    void resendCode_cooldownActiveWithNonPositiveOrNullExpire_rejectedWithGenericMessage(Long expireSeconds) {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.setIfAbsent(eq(RESEND_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(redisTemplate.getExpire(RESEND_KEY)).thenReturn(expireSeconds);

        assertThatThrownBy(() -> emailVerificationService.resendCode(EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("잠시 후 다시 시도해 주세요.");

        verify(member, never()).updateEmailVerified(any());
    }

    @Test
    @DisplayName("인증 코드 재전송 - 정상 시 대기 시간 설정 → 실패 횟수 키 삭제 → 새 코드 저장 → 메일 발송 순서로 이뤄짐")
    void resendCode_success_startsCooldownThenDeletesFailKeyThenStoresCodeThenSendsMail() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.setIfAbsent(eq(RESEND_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);

        emailVerificationService.resendCode(EMAIL);

        InOrder order = inOrder(valueOperations, redisTemplate, mailService);
        order.verify(valueOperations).setIfAbsent(eq(RESEND_KEY), eq("1"), eq(Duration.ofSeconds(60)));
        order.verify(redisTemplate).delete(FAIL_KEY);
        order.verify(valueOperations).set(eq(CODE_KEY), anyString(), eq(Duration.ofMinutes(CODE_TTL_MINUTES)));
        order.verify(mailService).send(eq(EMAIL), eq(SUBJECT), anyString());
    }

    @Test
    @DisplayName("인증 코드 재전송 - 메일 발송이 MailSendException을 던지면 같은 예외를 그대로 던지고, 대기 시간 키는 삭제하지 않음")
    void resendCode_whenMailServiceFails_rethrowsSameExceptionWithoutDeletingResendKey() {

        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(valueOperations.setIfAbsent(eq(RESEND_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);

        MailSendException mailSendException = new MailSendException("메일 서버 연결 실패");
        doThrow(mailSendException).when(mailService).send(eq(EMAIL), eq(SUBJECT), anyString());

        assertThatThrownBy(() -> emailVerificationService.resendCode(EMAIL))
                .isSameAs(mailSendException);

        verify(redisTemplate, never()).delete(RESEND_KEY);
        verify(member, never()).updateEmailVerified(any());
    }
}
