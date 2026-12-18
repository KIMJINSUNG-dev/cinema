/***
 * 보조 이메일 관련 기능을 관리하는 서비스 클래스
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member;

import com.cinema.backend.global.exception.ConflictException;
import com.cinema.backend.global.exception.TooManyRequestsException;
import com.cinema.backend.global.mail.MailService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;

import static com.cinema.backend.domain.member.Member.normalizeEmail;
import static com.cinema.backend.global.util.VerificationCodeGenerator.generate;

@Service
@RequiredArgsConstructor
public class RecoveryEmailService {

    private final MemberRepository memberRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final MailService mailService;
    private final RecoveryEmailMailSender recoveryEmailMailSender;

    /* 코드 발송 관련 필드 */

    // 하루 최대 코드 요청 횟수
    private static final int MAX_DAILY_CODE_ISSUE_REQUESTS = 5;

    // 코드 재발급 대기시간
    private static final int RECOVERY_EMAIL_COOLDOWN_SECONDS = 60;

    // 하루 코드 요청 횟수 카운터 만료 시간
    private static final int DAILY_LIMIT_CODE_ISSUE_REQUESTS_HOURS = 24;

    // 코드 입력 최대 실패 횟수
    private static final int MAX_CONFIRM_ATTEMPTS = 5;

    @Value("${cinema.email-verification.code-ttl-minutes}")
    private long codeTtlMinutes;

    /* 메일 발송 관련 필드 */

    // 하루 최대 메일 발송 요청 횟수
    private static final int MAX_DAILY_MAIL_SEND_REQUESTS = 5;

    // 아이디 찾기 메일 발송 대기시간
    private static final int FIND_EMAIL_MAIL_SEND_COOLDOWN_SECONDS = 60;

    // 하루 메일 발송 요청 횟수 카운터 만료 시간
    private static final int DAILY_LIMIT_MAIL_SEND_REQUESTS_HOURS = 24;

    /* 코드 발송 관련 메서드 */

    private String buildRecoveryCodeKey(String memberEmail) {

        return "recovery-code:" + memberEmail;
    }

    private String buildPendingEmailKey(String memberEmail) {

        return "recovery-pending:" + memberEmail;
    }

    private String buildFailCountKey(String memberEmail) {

        return "recovery-fail:" + memberEmail;
    }

    private String buildRecoveryCodeCooldownKey(String memberEmail) {

        return "recovery-cooldown:" + memberEmail;
    }

    private String buildRecoveryEmailRegisterDailyRequestCountKey(String memberEmail) {

        return "recovery-daily:" + memberEmail;
    }

    /* 메일 발송 관련 메서드 */

    private String buildFindEmailCooldownKey(String recoveryEmail) {

        return "find-email-cooldown:" + recoveryEmail;
    }

    private String buildFindEmailDailyRequestCountKey(String recoveryEmail) {

        return "find-email-daily:" + recoveryEmail;
    }

    public void requestRegistration(String memberEmail, String recoveryEmail) {

        String normalizedRecoveryEmail = normalizeEmail(recoveryEmail);

        Member member = memberRepository.findByEmail(memberEmail);

        if (member == null) {

            throw new IllegalArgumentException("존재하지 않는 회원입니다.");
        }

        if (member.getEmail().equals(normalizedRecoveryEmail)) {

            throw new IllegalArgumentException("가입 이메일과 다른 이메일을 입력해 주세요.");
        }

        if (normalizedRecoveryEmail.equals(member.getRecoveryEmail())) {

            throw new ConflictException("이미 등록된 보조 이메일입니다.");
        }

        String recoveryCodeKey = buildRecoveryCodeKey(member.getEmail());
        String recoveryCooldownKey = buildRecoveryCodeCooldownKey(member.getEmail());
        String dailyCodeIssueRequestCountKey = buildRecoveryEmailRegisterDailyRequestCountKey(member.getEmail());

        Boolean isCooldownStarted = redisTemplate.opsForValue()
                .setIfAbsent(
                        recoveryCooldownKey,
                        "1",
                        Duration.ofSeconds(RECOVERY_EMAIL_COOLDOWN_SECONDS)
                );

        if (!Boolean.TRUE.equals(isCooldownStarted)) {

            Long cooldownTime = redisTemplate.getExpire(recoveryCooldownKey);
            String message = cooldownTime != null && cooldownTime > 0
                    ? String.format("%d초 후 다시 시도해 주세요.", cooldownTime)
                    : "잠시 후 다시 시도해 주세요.";
            throw new TooManyRequestsException(message);
        }

        Long requestCount = redisTemplate.opsForValue().increment(dailyCodeIssueRequestCountKey);

        if (requestCount != null && requestCount == 1) {

            redisTemplate.expire(
                    dailyCodeIssueRequestCountKey,
                    Duration.ofHours(DAILY_LIMIT_CODE_ISSUE_REQUESTS_HOURS)
            );
        }

        if (requestCount != null && requestCount > MAX_DAILY_CODE_ISSUE_REQUESTS) {

            throw new TooManyRequestsException("오늘 요청 가능한 횟수를 초과했습니다. 내일 다시 시도해 주세요.");
        }

        String code = generate();
        String recoveryEmailKey = buildPendingEmailKey(member.getEmail());
        String failCountKey = buildFailCountKey(member.getEmail());

        redisTemplate.opsForValue().set(recoveryCodeKey, code, Duration.ofMinutes(codeTtlMinutes));
        redisTemplate.opsForValue().set(recoveryEmailKey, normalizedRecoveryEmail, Duration.ofMinutes(codeTtlMinutes));

        redisTemplate.delete(failCountKey);

        mailService.send(
                normalizedRecoveryEmail,
                "[Cinema] 보조 이메일 인증 코드",
                "인증 코드: "
                        + code
                        + "\n해당 코드는 " + codeTtlMinutes + "분간 유효합니다."
                        + "\n요청한 적이 없다면 이 메일을 무시해 주세요."
        );
    }

    @Transactional
    public void confirm(String memberEmail, String code) {

        Member member = memberRepository.findByEmail(memberEmail);

        if (member == null) {

            throw new IllegalArgumentException("존재하지 않는 회원입니다.");
        }

        String codeKey = buildRecoveryCodeKey(member.getEmail());
        String recoveryEmailKey = buildPendingEmailKey(member.getEmail());
        String failCountKey = buildFailCountKey(member.getEmail());
        String realCode = redisTemplate.opsForValue().get(codeKey);

        if (realCode == null) {

            throw new IllegalArgumentException("인증 코드가 만료되었습니다. 코드를 다시 받아 주세요.");
        }

        if (!realCode.equals(code)) {

            Long failCount = redisTemplate.opsForValue().increment(failCountKey);

            if (failCount != null && failCount == 1) {

                redisTemplate.expire(failCountKey, Duration.ofMinutes(codeTtlMinutes));
            }

            if (failCount != null && failCount >= MAX_CONFIRM_ATTEMPTS) {

                redisTemplate.delete(codeKey);
                redisTemplate.delete(recoveryEmailKey);
                redisTemplate.delete(failCountKey);

                throw new TooManyRequestsException("인증 시도 횟수를 초과했습니다. 코드를 다시 받아 주세요.");
            }

            throw new IllegalArgumentException("인증 코드가 올바르지 않습니다.");
        }

        String recoveryEmail = redisTemplate.opsForValue().get(recoveryEmailKey);

        if (recoveryEmail == null) {

            throw new IllegalArgumentException("인증 코드가 만료되었습니다. 코드를 다시 받아 주세요.");
        }

        member.updateRecoveryEmail(recoveryEmail);

        redisTemplate.delete(codeKey);
        redisTemplate.delete(recoveryEmailKey);
        redisTemplate.delete(failCountKey);
    }

    @Transactional
    public void delete(String memberEmail) {

        Member member = memberRepository.findByEmail(memberEmail);

        if (member == null) {

            throw new IllegalArgumentException("존재하지 않는 회원입니다.");
        }

        member.clearRecoveryEmail();
        redisTemplate.delete(buildRecoveryCodeKey(member.getEmail()));
        redisTemplate.delete(buildPendingEmailKey(member.getEmail()));
        redisTemplate.delete(buildFailCountKey(member.getEmail()));
    }

    public void requestRegisteredEmails(String recoveryEmail) {

        String normalizedRecoveryEmail = normalizeEmail(recoveryEmail);

        String mailSendCooldownKey = buildFindEmailCooldownKey(normalizedRecoveryEmail);
        String mailSendDailyRequestCountKey = buildFindEmailDailyRequestCountKey(normalizedRecoveryEmail);

        Boolean isCooldownStarted = redisTemplate.opsForValue()
                .setIfAbsent(
                        mailSendCooldownKey,
                        "1",
                        Duration.ofSeconds(FIND_EMAIL_MAIL_SEND_COOLDOWN_SECONDS)
                );

        if (!Boolean.TRUE.equals(isCooldownStarted)) {

            Long cooldownTime = redisTemplate.getExpire(mailSendCooldownKey);
            String message = cooldownTime != null && cooldownTime > 0
                    ? String.format("%d초 후 다시 시도해 주세요.", cooldownTime)
                    : "잠시 후 다시 시도해 주세요.";
            throw new TooManyRequestsException(message);
        }

        Long requestCount = redisTemplate.opsForValue().increment(mailSendDailyRequestCountKey);

        if (requestCount != null && requestCount == 1) {

            redisTemplate.expire(
                    mailSendDailyRequestCountKey,
                    Duration.ofHours(DAILY_LIMIT_MAIL_SEND_REQUESTS_HOURS)
            );
        }

        if (requestCount != null && requestCount > MAX_DAILY_MAIL_SEND_REQUESTS) {

            throw new TooManyRequestsException("오늘 요청 가능한 횟수를 초과했습니다. 내일 다시 시도해 주세요.");
        }

        List<String> memberEmails = memberRepository.findAllByRecoveryEmail(normalizedRecoveryEmail)
                .stream()
                .filter(member -> !Boolean.TRUE.equals(member.getIsWithdrawn()))
                .map(Member::getEmail)
                .toList();

        if (!memberEmails.isEmpty()) {

            recoveryEmailMailSender.sendRegisteredEmails(normalizedRecoveryEmail, memberEmails);
        }
    }
}
