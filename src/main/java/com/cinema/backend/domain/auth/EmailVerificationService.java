/***
 * 이메일 인증을 관리하는 서비스 클래스
 * 작성이력
 * -2026-12-14: 파일 생성 및 작성
 * -2026-12-15: 인증 코드 확인 메서드 confirm() 및 관련 필드, 편의 메서드 추가
 * -2026-12-15: 인증 코드 재전송 메서드 resendCode() 및 관련 필드, 편의 메서드 추가
 * -2026-12-18: 인증 코드 생성 코드를 VerificationCodeGenerator.java로 이동 및 기존 관련 코드 삭제
 * -2026-12-18: 이메일 내용(인증 코드 관련 안내문) 보완
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.global.exception.ConflictException;
import com.cinema.backend.global.exception.TooManyRequestsException;
import com.cinema.backend.global.mail.MailService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

import static com.cinema.backend.global.util.VerificationCodeGenerator.generate;

@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private final RedisTemplate<String, String> redisTemplate;
    private final MailService mailService;
    private final MemberRepository memberRepository;

    // 최대 허용 실패 횟수
    private static final int MAX_CONFIRM_ATTEMPTS = 5;

    // 코드 재발급 대기시간
    private static final int RESEND_COOLDOWN_SECONDS = 60;

    @Value("${cinema.email-verification.code-ttl-minutes}")
    private long codeTtlMinutes;

    private String buildCodeKey(String email) {

        return "email-verify:" + email;
    }

    private String buildCodeFailCountKey(String email) {

        return "email-verify-fail:" + email;
    }

    private String buildCodeResendKey(String email) {

        return "email-verify-resend:" + email;
    }

    public void sendCode(String email) {

        String key = buildCodeKey(email);
        String code = generate();
        redisTemplate.opsForValue().set(key, code, Duration.ofMinutes(codeTtlMinutes));
        mailService.send(
                email,
                "[Cinema] 이메일 인증 코드",
                "인증 코드: "
                        + code
                        + "\n해당 코드는 " + codeTtlMinutes + "분간 유효합니다."
                        + "\n요청한 적이 없다면 이 메일을 무시해 주세요."
        );
    }

    public void resendCode(String email) {

        Member member = memberRepository.findByEmail(email);

        if (member == null) {

            throw new IllegalArgumentException("존재하지 않는 회원입니다.");
        }

        if (Boolean.TRUE.equals(member.getEmailVerified())) {

            throw new ConflictException("이미 인증된 이메일입니다.");
        }

        String resendCodeKey = buildCodeResendKey(member.getEmail());

        Boolean isCooldownStarted = redisTemplate.opsForValue()
                .setIfAbsent(resendCodeKey, "1", Duration.ofSeconds(RESEND_COOLDOWN_SECONDS));

        if (!Boolean.TRUE.equals(isCooldownStarted)) {

            Long cooldownTime = redisTemplate.getExpire(resendCodeKey);
            String message = cooldownTime != null && cooldownTime > 0
                    ? String.format("%d초 후 다시 시도해 주세요.", cooldownTime)
                    : "잠시 후 다시 시도해 주세요.";
            throw new TooManyRequestsException(message);
        }

        redisTemplate.delete(buildCodeFailCountKey(member.getEmail()));
        sendCode(member.getEmail());
    }

    @Transactional
    public void confirm(String email, String code) {

        Member member = memberRepository.findByEmail(email);

        if (member == null) {

            throw new IllegalArgumentException("존재하지 않는 회원입니다.");
        }

        if (Boolean.TRUE.equals(member.getEmailVerified())) {

            throw new ConflictException("이미 인증된 이메일입니다.");
        }

        String codeKey = buildCodeKey(member.getEmail());
        String realCode = redisTemplate.opsForValue().get(codeKey);
        String failCountKey = buildCodeFailCountKey(member.getEmail());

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
                redisTemplate.delete(failCountKey);
                throw new TooManyRequestsException("인증 시도 횟수를 초과했습니다. 코드를 다시 받아 주세요.");
            }

            throw new IllegalArgumentException("인증 코드가 올바르지 않습니다.");
        }

        member.updateEmailVerified(true);
        redisTemplate.delete(codeKey);
        redisTemplate.delete(failCountKey);
    }
}
