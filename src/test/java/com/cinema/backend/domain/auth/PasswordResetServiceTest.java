/***
 * PasswordResetService.java의 비밀번호 재설정(코드 요청 · 재설정)을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 비밀번호 재설정 테스트 작성
 * - RedisTemplate<String, String> · ValueOperations<String, String> · PasswordResetMailSender · PasswordEncoder ·
 *   RefreshTokenService · RateLimitService · MemberRepository는 Mockito mock()으로 대체,
 *   EmailVerificationServiceTest.java와 같은 방식으로 생성자에 직접 주입
 * - @Value로 주입되는 codeTtlMinutes 필드는 단위 테스트에서 값이 주입되지 않으므로 ReflectionTestUtils로 직접 설정
 * - Member는 AuthServiceTest.java · EmailVerificationServiceTest.java와 같이 mock()으로 대체함(protected 기본
 *   생성자라 필드 초기값이 실행되지 않으므로, 각 테스트가 가정하는 상태(getIsWithdrawn() 등)를 명시적으로 스텁함)
 * - 코드 · 실패 횟수 · 대기 · 하루 횟수 키는 PasswordResetMailSender.buildResetKey() 등의 규칙과 같은 리터럴로
 *   직접 구성함(EmailVerificationServiceTest.java와 같은 방식)
 * 작성이력
 * -2026-12-17: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.global.exception.TooManyRequestsException;
import com.cinema.backend.global.security.RateLimitService;
import com.cinema.backend.global.security.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetServiceTest {

    private static final String EMAIL = "test@test.com";
    private static final long CODE_TTL_MINUTES = 10L;

    // 대소문자 · 앞뒤 공백이 섞인 입력 (정규화하면 "minji@example.com"이 됨)
    private static final String RAW_MIXED_CASE_EMAIL = " Minji@Example.COM ";
    private static final String NORMALIZED_MIXED_CASE_EMAIL = "minji@example.com";

    private static final String NEW_PASSWORD = "newPassword1!";
    private static final String STORED_CODE = "654321";
    private static final String WRONG_CODE = "111111";

    // requestReset() · confirmReset()이 사용하는 Redis 키(PasswordResetService.java · PasswordResetMailSender.java의
    // buildXxxKey()와 같은 규칙)
    private static final String COOLDOWN_KEY = "pw-reset-cooldown:" + EMAIL;
    private static final String DAILY_COUNT_KEY = "pw-reset-daily:" + EMAIL;
    private static final String RESET_KEY = "pw-reset:" + EMAIL;
    private static final String RESET_FAIL_KEY = "pw-reset-fail:" + EMAIL;

    private RedisTemplate<String, String> redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private MemberRepository memberRepository;
    private PasswordResetMailSender passwordResetMailSender;
    private PasswordEncoder passwordEncoder;
    private RefreshTokenService refreshTokenService;
    private RateLimitService rateLimitService;
    private PasswordResetService passwordResetService;

    @BeforeEach
    void setUp() {

        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        memberRepository = mock(MemberRepository.class);
        passwordResetMailSender = mock(PasswordResetMailSender.class);
        passwordEncoder = mock(PasswordEncoder.class);
        refreshTokenService = mock(RefreshTokenService.class);
        rateLimitService = mock(RateLimitService.class);

        passwordResetService = new PasswordResetService(
                memberRepository,
                passwordResetMailSender,
                passwordEncoder,
                refreshTokenService,
                rateLimitService,
                redisTemplate
        );
        ReflectionTestUtils.setField(passwordResetService, "codeTtlMinutes", CODE_TTL_MINUTES);
    }

    // mock은 생성자 · 필드 초기값이 실행되지 않으므로, 각 테스트가 가정하는 탈퇴 상태를 매개변수로 받아
    // getIsWithdrawn()에 명시적으로 스텁함
    private Member memberWithEmail(String email, Boolean isWithdrawn) {

        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn(email);
        when(member.getIsWithdrawn()).thenReturn(isWithdrawn);
        return member;
    }

    // ===== requestReset() =====

    @Test
    @DisplayName("재설정 코드 요청 - 대기 시간 중(setIfAbsent 실패)이면 TooManyRequestsException, 하루 횟수 증가 · 회원 조회 · 발송 없음")
    void requestReset_cooldownActive_rejectedWithoutDailyCountOrMemberLookupOrMail() {

        when(valueOperations.setIfAbsent(eq(COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(false);

        assertThatThrownBy(() -> passwordResetService.requestReset(EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("잠시 후 다시 시도해 주세요.");

        verify(valueOperations, never()).increment(anyString());
        verify(memberRepository, never()).findByEmail(anyString());
        verify(passwordResetMailSender, never()).send(anyString());
    }

    @Test
    @DisplayName("재설정 코드 요청 - 하루 요청 횟수 첫 증가(1)면 하루 횟수 키에 24시간 TTL을 걺")
    void requestReset_firstDailyCount_expiresDailyCountKeyWith24Hours() {

        when(valueOperations.setIfAbsent(eq(COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(DAILY_COUNT_KEY)).thenReturn(1L);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(null);

        assertThatCode(() -> passwordResetService.requestReset(EMAIL)).doesNotThrowAnyException();

        verify(redisTemplate, times(1)).expire(DAILY_COUNT_KEY, Duration.ofHours(24));
    }

    @Test
    @DisplayName("재설정 코드 요청 - 하루 요청 횟수가 6(초과)이면 TooManyRequestsException, 회원 조회 · 발송 없음")
    void requestReset_dailyCountExceeded_rejectedWithoutMemberLookupOrMail() {

        when(valueOperations.setIfAbsent(eq(COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(DAILY_COUNT_KEY)).thenReturn(6L);

        assertThatThrownBy(() -> passwordResetService.requestReset(EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("오늘 요청 가능한 횟수를 초과했습니다. 내일 다시 시도해 주세요.");

        verify(memberRepository, never()).findByEmail(anyString());
        verify(passwordResetMailSender, never()).send(anyString());
    }

    @Test
    @DisplayName("재설정 코드 요청 - 활성 회원이면 mailSender.send(회원 이메일)이 1번 호출됨")
    void requestReset_activeMember_sendsMailOnce() {

        when(valueOperations.setIfAbsent(eq(COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(DAILY_COUNT_KEY)).thenReturn(2L);
        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);

        passwordResetService.requestReset(EMAIL);

        verify(passwordResetMailSender, times(1)).send(EMAIL);
    }

    @Test
    @DisplayName("재설정 코드 요청 - 회원이 없으면 발송 없이 예외 없이 정상 종료됨(가입 여부를 알려 주지 않기 위함)")
    void requestReset_memberNotFound_doesNotSendMailAndCompletesWithoutException() {

        when(valueOperations.setIfAbsent(eq(COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(DAILY_COUNT_KEY)).thenReturn(2L);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(null);

        assertThatCode(() -> passwordResetService.requestReset(EMAIL)).doesNotThrowAnyException();

        verify(passwordResetMailSender, never()).send(anyString());
    }

    @Test
    @DisplayName("재설정 코드 요청 - 탈퇴 회원이면 발송 없이 예외 없이 정상 종료됨(가입 여부를 알려 주지 않기 위함)")
    void requestReset_withdrawnMember_doesNotSendMailAndCompletesWithoutException() {

        when(valueOperations.setIfAbsent(eq(COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(DAILY_COUNT_KEY)).thenReturn(2L);
        Member member = memberWithEmail(EMAIL, true);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);

        assertThatCode(() -> passwordResetService.requestReset(EMAIL)).doesNotThrowAnyException();

        verify(passwordResetMailSender, never()).send(anyString());
    }

    @Test
    @DisplayName("재설정 코드 요청 - 대소문자 · 공백이 섞인 이메일도 정규화된 이메일로 대기 · 하루 횟수 키와 회원 조회가 이뤄짐")
    void requestReset_mixedCaseEmailInput_normalizesKeysAndMemberLookup() {

        String normalizedCooldownKey = "pw-reset-cooldown:" + NORMALIZED_MIXED_CASE_EMAIL;
        String normalizedDailyCountKey = "pw-reset-daily:" + NORMALIZED_MIXED_CASE_EMAIL;
        when(valueOperations.setIfAbsent(eq(normalizedCooldownKey), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(true);
        when(valueOperations.increment(normalizedDailyCountKey)).thenReturn(1L);
        when(memberRepository.findByEmail(NORMALIZED_MIXED_CASE_EMAIL)).thenReturn(null);

        passwordResetService.requestReset(RAW_MIXED_CASE_EMAIL);

        verify(valueOperations, times(1))
                .setIfAbsent(eq(normalizedCooldownKey), eq("1"), eq(Duration.ofSeconds(60)));
        verify(valueOperations, times(1)).increment(normalizedDailyCountKey);
        verify(memberRepository, times(1)).findByEmail(NORMALIZED_MIXED_CASE_EMAIL);
    }

    // ===== confirmReset() =====

    @Test
    @DisplayName("재설정 확인 - Redis에 저장된 코드가 없으면 실패 횟수 키가 증가하고 올바르지 않음 · 만료 문구의 IllegalArgumentException")
    void confirmReset_noStoredCode_incrementsFailKeyAndRejectsWithSameMessage() {

        when(valueOperations.get(RESET_KEY)).thenReturn(null);
        when(valueOperations.increment(RESET_FAIL_KEY)).thenReturn(1L);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, WRONG_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않거나 만료되었습니다.");

        verify(valueOperations, times(1)).increment(RESET_FAIL_KEY);
    }

    @Test
    @DisplayName("재설정 확인 - 코드가 틀리면 실패 횟수 키가 증가하고 저장된 코드가 없을 때와 같은 예외 · 문구로 거부됨")
    void confirmReset_wrongCode_incrementsFailKeyAndRejectsWithSameMessageAsNoStoredCode() {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RESET_FAIL_KEY)).thenReturn(1L);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, WRONG_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않거나 만료되었습니다.");

        verify(valueOperations, times(1)).increment(RESET_FAIL_KEY);
    }

    @Test
    @DisplayName("재설정 확인 - 틀린 코드, 첫 실패(1)면 실패 횟수 키에 TTL을 걺")
    void confirmReset_wrongCodeFirstFailure_expiresFailKey() {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RESET_FAIL_KEY)).thenReturn(1L);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, WRONG_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);

        verify(redisTemplate, times(1)).expire(RESET_FAIL_KEY, Duration.ofMinutes(CODE_TTL_MINUTES));
    }

    @ParameterizedTest(name = "실패 횟수 {0}")
    @ValueSource(longs = {2L, 3L, 4L})
    @DisplayName("재설정 확인 - 틀린 코드, 실패 횟수 2~4면 실패 횟수 키에 TTL을 걸지 않음")
    void confirmReset_wrongCodeMiddleFailureCount_doesNotExpireFailKey(long failCount) {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RESET_FAIL_KEY)).thenReturn(failCount);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, WRONG_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);

        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("재설정 확인 - 틀린 코드, 실패 횟수 5(최대)면 코드 키 · 실패 횟수 키를 삭제하고 TooManyRequestsException")
    void confirmReset_wrongCodeMaxAttemptsReached_deletesKeysAndRejects() {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RESET_FAIL_KEY)).thenReturn(5L);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, WRONG_CODE, NEW_PASSWORD))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("인증 시도 횟수를 초과했습니다. 코드를 다시 받아 주세요.");

        verify(redisTemplate, times(1)).delete(RESET_KEY);
        verify(redisTemplate, times(1)).delete(RESET_FAIL_KEY);
    }

    @Test
    @DisplayName("재설정 확인 - 대소문자 · 공백이 섞인 이메일로 틀린 코드를 보내도 정규화된 이메일의 실패 횟수 키가 증가함(정규화 누락 회귀 방지)")
    void confirmReset_wrongCodeWithMixedCaseEmail_incrementsNormalizedFailKey() {

        String normalizedResetKey = "pw-reset:" + NORMALIZED_MIXED_CASE_EMAIL;
        String normalizedResetFailKey = "pw-reset-fail:" + NORMALIZED_MIXED_CASE_EMAIL;
        when(valueOperations.get(normalizedResetKey)).thenReturn(STORED_CODE);
        when(valueOperations.increment(normalizedResetFailKey)).thenReturn(1L);

        assertThatThrownBy(() -> passwordResetService.confirmReset(RAW_MIXED_CASE_EMAIL, WRONG_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);

        verify(valueOperations, times(1)).increment(normalizedResetFailKey);
    }

    @Test
    @DisplayName("재설정 확인 - 코드가 맞아도 회원이 없으면 코드가 틀렸을 때와 같은 예외 · 문구로 거부되고 비밀번호 변경 · 로그아웃이 없음")
    void confirmReset_correctCodeButMemberNotFound_rejectsWithSameMessageWithoutPasswordChangeOrLogout() {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(null);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, STORED_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않거나 만료되었습니다.");

        verify(passwordEncoder, never()).encode(anyString());
        verify(refreshTokenService, never()).deleteAll(anyString());
        verify(rateLimitService, never()).clearFailures(anyString());
    }

    @Test
    @DisplayName("재설정 확인 - 코드가 맞아도 탈퇴 회원이면 회원이 없을 때와 같은 예외 · 문구로 거부되고 비밀번호 변경 · 로그아웃이 없음")
    void confirmReset_correctCodeButWithdrawnMember_rejectsWithSameMessageAsMemberNotFound() {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        Member member = memberWithEmail(EMAIL, true);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);

        assertThatThrownBy(() -> passwordResetService.confirmReset(EMAIL, STORED_CODE, NEW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않거나 만료되었습니다.");

        verify(member, never()).updatePassword(anyString());
        verify(passwordEncoder, never()).encode(anyString());
        verify(refreshTokenService, never()).deleteAll(anyString());
        verify(rateLimitService, never()).clearFailures(anyString());
    }

    @Test
    @DisplayName("재설정 확인 - 코드가 맞고 활성 회원이면 암호화된 새 비밀번호로 변경되고, 코드 · 실패 키 삭제, 로그아웃 · 로그인 실패 기록 초기화가 이뤄지며 실패 횟수 증가는 없음")
    void confirmReset_correctCodeWithActiveMember_updatesPasswordAndCleansUpWithoutFailIncrement() {

        when(valueOperations.get(RESET_KEY)).thenReturn(STORED_CODE);
        Member member = memberWithEmail(EMAIL, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(member);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn("encoded-password");

        passwordResetService.confirmReset(EMAIL, STORED_CODE, NEW_PASSWORD);

        verify(member, times(1)).updatePassword("encoded-password");
        verify(redisTemplate, times(1)).delete(RESET_KEY);
        verify(redisTemplate, times(1)).delete(RESET_FAIL_KEY);
        verify(refreshTokenService, times(1)).deleteAll(EMAIL);
        verify(rateLimitService, times(1)).clearFailures(EMAIL);
        verify(valueOperations, never()).increment(anyString());
    }
}
