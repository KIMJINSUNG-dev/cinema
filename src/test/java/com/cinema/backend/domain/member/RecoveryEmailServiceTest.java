/***
 * RecoveryEmailService.java의 보조 이메일 등록(코드 요청 · 확인 · 삭제)과 가입 이메일 찾기 요청을
 * 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 보조 이메일 등록 · 가입 이메일 찾기 테스트 작성
 * - RedisTemplate<String, String> · ValueOperations<String, String> · MemberRepository · MailService ·
 *   RecoveryEmailMailSender는 Mockito mock()으로 대체, PasswordResetServiceTest.java와 같은 방식으로
 *   생성자에 직접 주입
 * - @Value로 주입되는 codeTtlMinutes 필드는 단위 테스트에서 값이 주입되지 않으므로 ReflectionTestUtils로 직접 설정
 * - Member는 PasswordResetServiceTest.java · AuthServiceTest.java와 같이 mock()으로 대체함(protected 기본
 *   생성자라 필드 초기값이 실행되지 않으므로, 각 테스트가 가정하는 상태(getRecoveryEmail() · getIsWithdrawn() 등)를
 *   명시적으로 스텁함)
 * - 코드 · 대기 주소 · 실패 · 대기 · 하루 횟수 키는 RecoveryEmailService.buildXxxKey()와 같은 리터럴로
 *   직접 구성함(PasswordResetServiceTest.java와 같은 방식)
 * - confirm()은 코드 검증에 앞서 회원 조회가 먼저 이뤄지므로(member.getEmail()로 키를 구성), confirm() 테스트는
 *   모두 존재하는 회원을 전제로 작성함(회원 없음 시나리오는 요청 범위에 없어 별도로 추가하지 않음)
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member;

import com.cinema.backend.global.exception.ConflictException;
import com.cinema.backend.global.exception.TooManyRequestsException;
import com.cinema.backend.global.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.MailSendException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecoveryEmailServiceTest {

    private static final String MEMBER_EMAIL = "test@test.com";
    private static final long CODE_TTL_MINUTES = 10L;

    private static final String NEW_RECOVERY_EMAIL = "recovery@test.com";
    private static final String EXISTING_RECOVERY_EMAIL = "old-recovery@test.com";
    private static final String PENDING_RECOVERY_EMAIL = "pending@test.com";

    // 대소문자 · 앞뒤 공백이 섞인 입력 (정규화하면 "minji@example.com"이 됨)
    private static final String RAW_MIXED_CASE_RECOVERY_EMAIL = " MinJi@Example.COM ";
    private static final String NORMALIZED_MIXED_CASE_RECOVERY_EMAIL = "minji@example.com";

    private static final String STORED_CODE = "654321";
    private static final String WRONG_CODE = "111111";

    // requestRegistration() · confirm() · delete()가 사용하는 Redis 키
    // (RecoveryEmailService.java의 buildXxxKey()와 같은 규칙)
    private static final String RECOVERY_CODE_KEY = "recovery-code:" + MEMBER_EMAIL;
    private static final String RECOVERY_PENDING_KEY = "recovery-pending:" + MEMBER_EMAIL;
    private static final String RECOVERY_FAIL_KEY = "recovery-fail:" + MEMBER_EMAIL;
    private static final String RECOVERY_COOLDOWN_KEY = "recovery-cooldown:" + MEMBER_EMAIL;
    private static final String RECOVERY_DAILY_KEY = "recovery-daily:" + MEMBER_EMAIL;

    // requestRegisteredEmails()가 사용하는 Redis 키
    private static final String FIND_EMAIL_COOLDOWN_KEY = "find-email-cooldown:" + NEW_RECOVERY_EMAIL;
    private static final String FIND_EMAIL_DAILY_KEY = "find-email-daily:" + NEW_RECOVERY_EMAIL;

    private RedisTemplate<String, String> redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private MemberRepository memberRepository;
    private MailService mailService;
    private RecoveryEmailMailSender recoveryEmailMailSender;
    private RecoveryEmailService recoveryEmailService;

    @BeforeEach
    void setUp() {

        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        memberRepository = mock(MemberRepository.class);
        mailService = mock(MailService.class);
        recoveryEmailMailSender = mock(RecoveryEmailMailSender.class);

        recoveryEmailService = new RecoveryEmailService(
                memberRepository,
                redisTemplate,
                mailService,
                recoveryEmailMailSender
        );
        ReflectionTestUtils.setField(recoveryEmailService, "codeTtlMinutes", CODE_TTL_MINUTES);
    }

    // mock은 생성자 · 필드 초기값이 실행되지 않으므로, 각 테스트가 가정하는 이메일 · 보조 이메일 상태를
    // 매개변수로 받아 명시적으로 스텁함
    private Member mockMember(String email, String recoveryEmail) {

        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn(email);
        when(member.getRecoveryEmail()).thenReturn(recoveryEmail);
        return member;
    }

    private Member mockMemberWithWithdrawnState(String email, Boolean isWithdrawn) {

        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn(email);
        when(member.getIsWithdrawn()).thenReturn(isWithdrawn);
        return member;
    }

    // confirm() · delete()는 코드 검증보다 회원 조회가 먼저 이뤄지므로, 두 메서드의 테스트는
    // 존재하는 회원을 전제로 작성함(회원 없음은 각 메서드의 별도 테스트에서 다룸)
    private Member stubExistingMember() {

        Member member = mockMember(MEMBER_EMAIL, null);
        when(memberRepository.findByEmail(MEMBER_EMAIL)).thenReturn(member);
        return member;
    }

    private void stubValidMemberWithoutExistingRecoveryEmail() {

        Member member = mockMember(MEMBER_EMAIL, null);
        when(memberRepository.findByEmail(MEMBER_EMAIL)).thenReturn(member);
    }

    // ===== requestRegistration() =====

    @Test
    @DisplayName("코드 요청 - 회원이 없으면 IllegalArgumentException")
    void requestRegistration_memberNotFound_throwsIllegalArgumentException() {

        when(memberRepository.findByEmail(MEMBER_EMAIL)).thenReturn(null);

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("존재하지 않는 회원입니다.");
    }

    @Test
    @DisplayName("코드 요청 - 대소문자 · 공백만 다를 뿐 가입 이메일과 같은 주소면 IllegalArgumentException, Redis 접근 없음")
    void requestRegistration_recoveryEmailSameAsMemberEmailMixedCase_rejectedWithoutRedisAccess() {

        Member member = mockMember(MEMBER_EMAIL, null);
        when(memberRepository.findByEmail(MEMBER_EMAIL)).thenReturn(member);
        String mixedCaseSameEmail = " " + MEMBER_EMAIL.toUpperCase(Locale.ROOT) + " ";

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, mixedCaseSameEmail))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("가입 이메일과 다른 이메일을 입력해 주세요.");

        verify(valueOperations, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(mailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("코드 요청 - 이미 등록된 보조 이메일과 같은 주소면 ConflictException")
    void requestRegistration_recoveryEmailAlreadyRegistered_rejectedWithConflictException() {

        Member member = mockMember(MEMBER_EMAIL, EXISTING_RECOVERY_EMAIL);
        when(memberRepository.findByEmail(MEMBER_EMAIL)).thenReturn(member);

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, EXISTING_RECOVERY_EMAIL))
                .isInstanceOf(ConflictException.class)
                .hasMessage("이미 등록된 보조 이메일입니다.");
    }

    @Test
    @DisplayName("코드 요청 - 보조 이메일이 아직 없는 회원(getRecoveryEmail() null)이어도 예외 없이 정상 진행됨(첫 등록 NPE 회귀 방지)")
    void requestRegistration_memberWithoutExistingRecoveryEmail_doesNotThrowNpe() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(1L);

        assertThatCode(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("코드 요청 - 대기 중(setIfAbsent 실패)이고 남은 시간이 42초면 \"42초 후...\" 문구, 코드 키의 getExpire는 호출되지 않음")
    void requestRegistration_cooldownActiveWithRemaining42Seconds_rejectedWithSecondsMessage() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(redisTemplate.getExpire(RECOVERY_COOLDOWN_KEY)).thenReturn(42L);

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("42초 후 다시 시도해 주세요.");

        verify(redisTemplate, never()).getExpire(RECOVERY_CODE_KEY);
    }

    @ParameterizedTest(name = "남은 시간 {0}")
    @ValueSource(longs = {0L, -2L})
    @DisplayName("코드 요청 - 대기 중이고 남은 시간이 0 이하면 \"잠시 후...\" 문구, 코드 키의 getExpire는 호출되지 않음")
    void requestRegistration_cooldownActiveWithNonPositiveRemaining_rejectedWithGenericMessage(long remaining) {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(redisTemplate.getExpire(RECOVERY_COOLDOWN_KEY)).thenReturn(remaining);

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("잠시 후 다시 시도해 주세요.");

        verify(redisTemplate, never()).getExpire(RECOVERY_CODE_KEY);
    }

    @Test
    @DisplayName("코드 요청 - 대기 중이고 남은 시간이 null이면 \"잠시 후...\" 문구, 코드 키의 getExpire는 호출되지 않음")
    void requestRegistration_cooldownActiveWithNullRemaining_rejectedWithGenericMessage() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(redisTemplate.getExpire(RECOVERY_COOLDOWN_KEY)).thenReturn(null);

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("잠시 후 다시 시도해 주세요.");

        verify(redisTemplate, never()).getExpire(RECOVERY_CODE_KEY);
    }

    @Test
    @DisplayName("코드 요청 - 하루 요청 횟수 첫 증가(1)면 하루 횟수 키에 24시간 TTL을 걺")
    void requestRegistration_firstDailyCount_expiresDailyCountKeyWith24Hours() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(1L);

        recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL);

        verify(redisTemplate, times(1)).expire(RECOVERY_DAILY_KEY, Duration.ofHours(24));
    }

    @Test
    @DisplayName("코드 요청 - 하루 요청 횟수가 5(허용 한도)면 정상 진행됨")
    void requestRegistration_dailyCountAtLimit_proceedsSuccessfully() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(5L);

        assertThatCode(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("코드 요청 - 하루 요청 횟수가 6(초과)이면 TooManyRequestsException, 발송 없음")
    void requestRegistration_dailyCountExceeded_rejectedWithoutMail() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(6L);

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("오늘 요청 가능한 횟수를 초과했습니다. 내일 다시 시도해 주세요.");

        verify(mailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("코드 요청 - 정상 요청이면 코드 · 대기 주소 키가 10분 TTL로 저장되고(대기 키 값은 정규화된 주소 자체), "
            + "실패 키가 삭제되며, 보조 주소로 코드 · \"10분\" · \"무시\"가 담긴 메일이 발송됨")
    void requestRegistration_validRequest_storesCodeAndPendingEmailAndSendsMail() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(1L);

        recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL);

        var codeCaptor = forClass(String.class);
        verify(valueOperations, times(1))
                .set(eq(RECOVERY_CODE_KEY), codeCaptor.capture(), eq(Duration.ofMinutes(CODE_TTL_MINUTES)));
        assertThat(codeCaptor.getValue()).matches("\\d{6}");

        // 대기 키에는 키 이름이 아니라 정규화된 보조 주소 자체가 저장되어야 함(회귀 방지)
        verify(valueOperations, times(1))
                .set(eq(RECOVERY_PENDING_KEY), eq(NEW_RECOVERY_EMAIL), eq(Duration.ofMinutes(CODE_TTL_MINUTES)));

        verify(redisTemplate, times(1)).delete(RECOVERY_FAIL_KEY);

        var textCaptor = forClass(String.class);
        verify(mailService, times(1))
                .send(eq(NEW_RECOVERY_EMAIL), eq("[Cinema] 보조 이메일 인증 코드"), textCaptor.capture());
        assertThat(textCaptor.getValue()).contains(codeCaptor.getValue());
        assertThat(textCaptor.getValue()).contains(CODE_TTL_MINUTES + "분");
        assertThat(textCaptor.getValue()).contains("무시");
    }

    @Test
    @DisplayName("코드 요청 - 메일 발송이 MailSendException이면 같은 예외가 그대로 전파됨")
    void requestRegistration_mailServiceFails_propagatesSameException() {

        stubValidMemberWithoutExistingRecoveryEmail();
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(1L);
        doThrow(new MailSendException("메일 서버 연결 실패"))
                .when(mailService).send(eq(NEW_RECOVERY_EMAIL), anyString(), anyString());

        assertThatThrownBy(() -> recoveryEmailService.requestRegistration(MEMBER_EMAIL, NEW_RECOVERY_EMAIL))
                .isInstanceOf(MailSendException.class);
    }

    @Test
    @DisplayName("코드 요청 - 모든 Redis 키가 member.getEmail()(DB의 가입 이메일) 기준으로 만들어짐(입력한 memberEmail 기준 아님)")
    void requestRegistration_allKeysBuiltFromMemberEntityEmail_notFromRawInputParam() {

        String rawInputMemberEmail = "TEST@TEST.com";
        Member member = mockMember(MEMBER_EMAIL, null);
        when(memberRepository.findByEmail(rawInputMemberEmail)).thenReturn(member);
        when(valueOperations.setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true);
        when(valueOperations.increment(RECOVERY_DAILY_KEY)).thenReturn(1L);

        recoveryEmailService.requestRegistration(rawInputMemberEmail, NEW_RECOVERY_EMAIL);

        verify(valueOperations, times(1))
                .setIfAbsent(eq(RECOVERY_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60)));
        verify(valueOperations, times(1)).increment(RECOVERY_DAILY_KEY);
        verify(valueOperations, never())
                .setIfAbsent(eq("recovery-cooldown:" + rawInputMemberEmail), anyString(), any(Duration.class));
    }

    // ===== confirm() =====

    @Test
    @DisplayName("코드 확인 - 저장된 코드가 없으면 만료 문구의 IllegalArgumentException, 실패 횟수 증가 없음")
    void confirm_noStoredCode_rejectedWithExpiredMessageWithoutFailIncrement() {

        stubExistingMember();
        when(valueOperations.get(RECOVERY_CODE_KEY)).thenReturn(null);

        assertThatThrownBy(() -> recoveryEmailService.confirm(MEMBER_EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 만료되었습니다. 코드를 다시 받아 주세요.");

        verify(valueOperations, never()).increment(anyString());
    }

    @Test
    @DisplayName("코드 확인 - 틀린 코드, 첫 실패(1)면 실패 횟수 키에 10분 TTL을 걺")
    void confirm_wrongCodeFirstFailure_expiresFailKeyWithCodeTtl() {

        stubExistingMember();
        when(valueOperations.get(RECOVERY_CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RECOVERY_FAIL_KEY)).thenReturn(1L);

        assertThatThrownBy(() -> recoveryEmailService.confirm(MEMBER_EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 올바르지 않습니다.");

        verify(redisTemplate, times(1)).expire(RECOVERY_FAIL_KEY, Duration.ofMinutes(CODE_TTL_MINUTES));
    }

    @ParameterizedTest(name = "실패 횟수 {0}")
    @ValueSource(longs = {2L, 3L, 4L})
    @DisplayName("코드 확인 - 틀린 코드, 실패 횟수 2~4면 실패 횟수 키에 TTL을 걸지 않음")
    void confirm_wrongCodeMiddleFailureCount_doesNotExpireFailKey(long failCount) {

        stubExistingMember();
        when(valueOperations.get(RECOVERY_CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RECOVERY_FAIL_KEY)).thenReturn(failCount);

        assertThatThrownBy(() -> recoveryEmailService.confirm(MEMBER_EMAIL, WRONG_CODE))
                .isInstanceOf(IllegalArgumentException.class);

        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("코드 확인 - 틀린 코드, 실패 횟수 5(최대)면 코드 · 대기 주소 · 실패 키를 삭제하고 TooManyRequestsException")
    void confirm_wrongCodeMaxAttemptsReached_deletesKeysAndRejects() {

        stubExistingMember();
        when(valueOperations.get(RECOVERY_CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.increment(RECOVERY_FAIL_KEY)).thenReturn(5L);

        assertThatThrownBy(() -> recoveryEmailService.confirm(MEMBER_EMAIL, WRONG_CODE))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("인증 시도 횟수를 초과했습니다. 코드를 다시 받아 주세요.");

        verify(redisTemplate, times(1)).delete(RECOVERY_CODE_KEY);
        verify(redisTemplate, times(1)).delete(RECOVERY_PENDING_KEY);
        verify(redisTemplate, times(1)).delete(RECOVERY_FAIL_KEY);
    }

    @Test
    @DisplayName("코드 확인 - 코드는 맞지만 대기 중인 보조 주소가 없으면(null) 만료 문구의 IllegalArgumentException, "
            + "updateRecoveryEmail 호출 없음")
    void confirm_correctCodeButNoPendingEmail_rejectedWithExpiredMessageWithoutUpdate() {

        Member member = stubExistingMember();
        when(valueOperations.get(RECOVERY_CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.get(RECOVERY_PENDING_KEY)).thenReturn(null);

        assertThatThrownBy(() -> recoveryEmailService.confirm(MEMBER_EMAIL, STORED_CODE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("인증 코드가 만료되었습니다. 코드를 다시 받아 주세요.");

        verify(member, never()).updateRecoveryEmail(anyString());
    }

    @Test
    @DisplayName("코드 확인 - 코드가 맞고 대기 주소가 있으면 updateRecoveryEmail이 1번 호출되고, "
            + "코드 · 대기 주소 · 실패 키가 1회용으로 삭제됨")
    void confirm_correctCodeWithPendingEmail_updatesRecoveryEmailAndCleansUpKeysOnce() {

        Member member = stubExistingMember();
        when(valueOperations.get(RECOVERY_CODE_KEY)).thenReturn(STORED_CODE);
        when(valueOperations.get(RECOVERY_PENDING_KEY)).thenReturn(PENDING_RECOVERY_EMAIL);

        recoveryEmailService.confirm(MEMBER_EMAIL, STORED_CODE);

        verify(member, times(1)).updateRecoveryEmail(PENDING_RECOVERY_EMAIL);
        verify(redisTemplate, times(1)).delete(RECOVERY_CODE_KEY);
        verify(redisTemplate, times(1)).delete(RECOVERY_PENDING_KEY);
        verify(redisTemplate, times(1)).delete(RECOVERY_FAIL_KEY);
    }

    // ===== delete() =====

    @Test
    @DisplayName("보조 이메일 삭제 - clearRecoveryEmail이 1번 호출되고, 코드 · 대기 주소 · 실패 키가 삭제됨")
    void delete_existingMember_clearsRecoveryEmailAndDeletesKeys() {

        Member member = stubExistingMember();

        recoveryEmailService.delete(MEMBER_EMAIL);

        verify(member, times(1)).clearRecoveryEmail();
        verify(redisTemplate, times(1)).delete(RECOVERY_CODE_KEY);
        verify(redisTemplate, times(1)).delete(RECOVERY_PENDING_KEY);
        verify(redisTemplate, times(1)).delete(RECOVERY_FAIL_KEY);
    }

    @Test
    @DisplayName("보조 이메일 삭제 - 회원이 없으면 IllegalArgumentException")
    void delete_memberNotFound_throwsIllegalArgumentException() {

        when(memberRepository.findByEmail(MEMBER_EMAIL)).thenReturn(null);

        assertThatThrownBy(() -> recoveryEmailService.delete(MEMBER_EMAIL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("존재하지 않는 회원입니다.");
    }

    // ===== requestRegisteredEmails() =====

    @Test
    @DisplayName("가입 이메일 찾기 - 대기 중(setIfAbsent 실패)이면 TooManyRequestsException, 계정 조회 · 발송 없음")
    void requestRegisteredEmails_cooldownActive_rejectedWithoutLookupOrMail() {

        when(valueOperations.setIfAbsent(eq(FIND_EMAIL_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(false);

        assertThatThrownBy(() -> recoveryEmailService.requestRegisteredEmails(NEW_RECOVERY_EMAIL))
                .isInstanceOf(TooManyRequestsException.class);

        verify(memberRepository, never()).findAllByRecoveryEmail(anyString());
        verify(recoveryEmailMailSender, never()).sendRegisteredEmails(anyString(), anyList());
    }

    @Test
    @DisplayName("가입 이메일 찾기 - 하루 요청 횟수가 6(초과)이면 TooManyRequestsException, 계정 조회 · 발송 없음")
    void requestRegisteredEmails_dailyCountExceeded_rejectedWithoutLookupOrMail() {

        when(valueOperations.setIfAbsent(eq(FIND_EMAIL_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(true);
        when(valueOperations.increment(FIND_EMAIL_DAILY_KEY)).thenReturn(6L);

        assertThatThrownBy(() -> recoveryEmailService.requestRegisteredEmails(NEW_RECOVERY_EMAIL))
                .isInstanceOf(TooManyRequestsException.class);

        verify(memberRepository, never()).findAllByRecoveryEmail(anyString());
        verify(recoveryEmailMailSender, never()).sendRegisteredEmails(anyString(), anyList());
    }

    @Test
    @DisplayName("가입 이메일 찾기 - 등록된 계정이 없으면 발송 없이 예외 없이 정상 종료됨(가입 여부를 알려 주지 않기 위함)")
    void requestRegisteredEmails_noRegisteredAccounts_doesNotSendMailOrThrow() {

        when(valueOperations.setIfAbsent(eq(FIND_EMAIL_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(true);
        when(valueOperations.increment(FIND_EMAIL_DAILY_KEY)).thenReturn(1L);
        when(memberRepository.findAllByRecoveryEmail(NEW_RECOVERY_EMAIL)).thenReturn(List.of());

        assertThatCode(() -> recoveryEmailService.requestRegisteredEmails(NEW_RECOVERY_EMAIL))
                .doesNotThrowAnyException();

        verify(recoveryEmailMailSender, never()).sendRegisteredEmails(anyString(), anyList());
    }

    @Test
    @DisplayName("가입 이메일 찾기 - 활성 계정 2개면 sendRegisteredEmails(정규화 주소, 두 가입 이메일 목록)이 1번 호출됨")
    void requestRegisteredEmails_twoActiveAccounts_sendsMailWithBothEmailsOnce() {

        when(valueOperations.setIfAbsent(eq(FIND_EMAIL_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(true);
        when(valueOperations.increment(FIND_EMAIL_DAILY_KEY)).thenReturn(1L);
        Member activeMember1 = mockMemberWithWithdrawnState("a@test.com", false);
        Member activeMember2 = mockMemberWithWithdrawnState("b@test.com", false);
        when(memberRepository.findAllByRecoveryEmail(NEW_RECOVERY_EMAIL))
                .thenReturn(List.of(activeMember1, activeMember2));

        recoveryEmailService.requestRegisteredEmails(NEW_RECOVERY_EMAIL);

        verify(recoveryEmailMailSender, times(1))
                .sendRegisteredEmails(NEW_RECOVERY_EMAIL, List.of("a@test.com", "b@test.com"));
    }

    @Test
    @DisplayName("가입 이메일 찾기 - 활성 1 · 탈퇴 1이면 활성 계정의 이메일만 담겨 발송됨")
    void requestRegisteredEmails_oneActiveOneWithdrawn_sendsMailWithOnlyActiveEmail() {

        when(valueOperations.setIfAbsent(eq(FIND_EMAIL_COOLDOWN_KEY), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(true);
        when(valueOperations.increment(FIND_EMAIL_DAILY_KEY)).thenReturn(1L);
        Member activeMember = mockMemberWithWithdrawnState("a@test.com", false);
        Member withdrawnMember = mockMemberWithWithdrawnState("b@test.com", true);
        when(memberRepository.findAllByRecoveryEmail(NEW_RECOVERY_EMAIL))
                .thenReturn(List.of(activeMember, withdrawnMember));

        recoveryEmailService.requestRegisteredEmails(NEW_RECOVERY_EMAIL);

        verify(recoveryEmailMailSender, times(1))
                .sendRegisteredEmails(NEW_RECOVERY_EMAIL, List.of("a@test.com"));
    }

    @Test
    @DisplayName("가입 이메일 찾기 - 대소문자 · 공백이 섞인 입력도 정규화된 주소로 대기 · 하루 키와 계정 조회가 이뤄짐")
    void requestRegisteredEmails_mixedCaseInput_normalizesKeysAndLookup() {

        String normalizedCooldownKey = "find-email-cooldown:" + NORMALIZED_MIXED_CASE_RECOVERY_EMAIL;
        String normalizedDailyKey = "find-email-daily:" + NORMALIZED_MIXED_CASE_RECOVERY_EMAIL;
        when(valueOperations.setIfAbsent(eq(normalizedCooldownKey), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(true);
        when(valueOperations.increment(normalizedDailyKey)).thenReturn(1L);
        when(memberRepository.findAllByRecoveryEmail(NORMALIZED_MIXED_CASE_RECOVERY_EMAIL)).thenReturn(List.of());

        recoveryEmailService.requestRegisteredEmails(RAW_MIXED_CASE_RECOVERY_EMAIL);

        verify(valueOperations, times(1))
                .setIfAbsent(eq(normalizedCooldownKey), eq("1"), eq(Duration.ofSeconds(60)));
        verify(valueOperations, times(1)).increment(normalizedDailyKey);
        verify(memberRepository, times(1)).findAllByRecoveryEmail(NORMALIZED_MIXED_CASE_RECOVERY_EMAIL);
    }
}
