/***
 * 패스워드 재발급을 담당하는 서비스 클래스
 * 작성이력
 * -2026-12-17: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.global.exception.TooManyRequestsException;
import com.cinema.backend.global.security.RateLimitService;
import com.cinema.backend.global.security.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

import static com.cinema.backend.domain.auth.PasswordResetMailSender.buildResetFailKey;
import static com.cinema.backend.domain.auth.PasswordResetMailSender.buildResetKey;
import static com.cinema.backend.domain.member.Member.normalizeEmail;

@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private final MemberRepository memberRepository;
    private final PasswordResetMailSender passwordResetMailSender;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final RateLimitService rateLimitService;
    private final RedisTemplate<String, String> redisTemplate;

    // 하루 최대 코드 요청 횟수
    private static final int MAX_DAILY_REQUESTS = 5;

    // 코드 재발급 대기시간
    private static final int RESET_COOLDOWN_SECONDS = 60;

    // 하루 요청 횟수 카운터 만료 시간
    private static final int DAILY_LIMIT_REQUESTS_HOURS = 24;

    // 코드 입력 최대 실패 횟수
    private static final int MAX_CONFIRM_ATTEMPTS = 5;

    @Value("${cinema.email-verification.code-ttl-minutes}")
    private long codeTtlMinutes;

    private String buildCooldownKey(String email) {

        return "pw-reset-cooldown:" + email;
    }

    private String buildCountKey(String email) {

        return "pw-reset-daily:" + email;
    }

    public void requestReset(String email) {

        String normalizedEmail = normalizeEmail(email);
        String cooldownKey = buildCooldownKey(normalizedEmail);
        String countKey = buildCountKey(normalizedEmail);

        Boolean isCooldownStarted = redisTemplate.opsForValue()
                .setIfAbsent(cooldownKey, "1", Duration.ofSeconds(RESET_COOLDOWN_SECONDS));

        if (!Boolean.TRUE.equals(isCooldownStarted)) {

            throw new TooManyRequestsException("잠시 후 다시 시도해 주세요.");
        }

        Long resetCount = redisTemplate.opsForValue().increment(countKey);

        if (resetCount != null && resetCount == 1) {

            redisTemplate.expire(countKey, Duration.ofHours(DAILY_LIMIT_REQUESTS_HOURS));
        }

        if (resetCount != null && resetCount > MAX_DAILY_REQUESTS) {

            throw new TooManyRequestsException("오늘 요청 가능한 횟수를 초과했습니다. 내일 다시 시도해 주세요.");
        }

        Member member = memberRepository.findByEmail(normalizedEmail);
        if (member != null && !Boolean.TRUE.equals(member.getIsWithdrawn())) {

            passwordResetMailSender.send(member.getEmail());
        }
    }

    @Transactional
    public void confirmReset(String email, String code, String newPassword) {

        String normalizedEmail = normalizeEmail(email);
        String resetKey = buildResetKey(normalizedEmail);
        String resetFailKey = buildResetFailKey(normalizedEmail);
        String resetCode = redisTemplate.opsForValue().get(resetKey);

        if (resetCode == null || !resetCode.equals(code)) {

            Long failCount = redisTemplate.opsForValue().increment(resetFailKey);

            if (failCount != null && failCount == 1) {

                redisTemplate.expire(resetFailKey, Duration.ofMinutes(codeTtlMinutes));
            }

            if (failCount != null && failCount >= MAX_CONFIRM_ATTEMPTS) {

                redisTemplate.delete(resetKey);
                redisTemplate.delete(resetFailKey);

                throw new TooManyRequestsException("인증 시도 횟수를 초과했습니다. 코드를 다시 받아 주세요.");
            }

            throw new IllegalArgumentException("인증 코드가 올바르지 않거나 만료되었습니다.");
        }

        Member member = memberRepository.findByEmail(normalizedEmail);

        if (member == null || Boolean.TRUE.equals(member.getIsWithdrawn())) {

            throw new IllegalArgumentException("인증 코드가 올바르지 않거나 만료되었습니다.");
        }

        member.updatePassword(passwordEncoder.encode(newPassword));

        redisTemplate.delete(resetKey);
        redisTemplate.delete(resetFailKey);

        refreshTokenService.deleteAll(member.getEmail());
        rateLimitService.clearFailures(member.getEmail());
    }
}
