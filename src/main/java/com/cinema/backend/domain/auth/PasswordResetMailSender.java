/***
 * 패스워드 재발급 메일 발송을 담당하는 클래스
 * 작성이력
 * -2026-12-17: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.global.mail.MailService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;

@Component
@RequiredArgsConstructor
public class PasswordResetMailSender {

    private final RedisTemplate<String, String> redisTemplate;
    private final MailService mailService;

    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${cinema.email-verification.code-ttl-minutes}")
    private long codeTtlMinutes;

    static String buildResetKey(String email) {

        return "pw-reset:" + email;
    }

    static String buildResetFailKey(String email) {

        return "pw-reset-fail:" + email;
    }

    @Async
    public void send(String email) {

        String resetKey = buildResetKey(email);
        String resetFailKey = buildResetFailKey(email);
        String code = String.format("%06d", secureRandom.nextInt(1_000_000));
        redisTemplate.opsForValue().set(resetKey, code, Duration.ofMinutes(codeTtlMinutes));
        redisTemplate.delete(resetFailKey);

        try {

            mailService.send(
                    email,
                    "[Cinema] 비밀번호 재설정 코드",
                    "재설정 코드: "
                            + code
                            + "\n해당 코드는 " + codeTtlMinutes + "분간 유효합니다."
                            + "\n요청한 적이 없다면 이 메일을 무시해 주세요."
            );
        } catch (MailException e) {

            // MailService가 가린 이메일로 이미 WARN 로그가 남기 때문에
            // 중복 기록을 방지하기 위해 예외 처리
        }
    }
}
