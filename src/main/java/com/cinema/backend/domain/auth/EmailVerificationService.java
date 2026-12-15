/***
 * 이메일 인증을 관리하는 서비스 클래스
 * 작성이력
 * -2026-12-14: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.global.mail.MailService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;

@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private final RedisTemplate<String, String> redisTemplate;
    private final MailService mailService;

    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${cinema.email-verification.code-ttl-minutes}")
    private long codeTtlMinutes;

    private String buildKey(String email) {

        return "email-verify:" + email;
    }

    public void sendCode(String email) {

        String key = buildKey(email);
        String code = String.format("%06d", secureRandom.nextInt(1_000_000));
        redisTemplate.opsForValue().set(key, code, Duration.ofMinutes(codeTtlMinutes));
        mailService.send(
                email,
                "[Cinema] 이메일 인증 코드",
                "인증 코드: " + code + "\n해당 코드는 " + codeTtlMinutes + "분간 유효합니다."
        );
    }
}
