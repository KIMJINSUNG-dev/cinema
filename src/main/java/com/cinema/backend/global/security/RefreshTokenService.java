/***
 * Redis에서의 RefreshToken 저장/조회/삭제를 담당하는 클래스
 * 작성이력
 * -2026-09-11: 파일 생성 및 작성
 * -2026-11-02: redisTemplate.opsForValue().set() API 메서드 deprecated 문제로 새 구조로 대체
 *              기존 구조(deprecated):
 *              opsForValue()
 *                  .set(
 *                      buildKey(email, deviceId),
 *                      refreshToken,
 *                      refreshExpiration,
 *                      TimeUnit.MILLISECONDS
 *                  )
 *              새 구조:
 *              opsForValue()
 *                  .set(
 *                      buildKey(email, deviceId),
 *                      refreshToken,
 *                      Duration.ofMillis(refreshExpiration)
 *                  )
 * -2026-12-17: 특정 이메일의 모든 Refresh Token을 삭제하는 deleteAll() 메서드 및
 *              해당 메서드에서 사용되는 문자열 이스케이프 메서드 escapeGlob() 추가
 ***/
package com.cinema.backend.global.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RedisTemplate<String, String> redisTemplate;

    @Value("${jwt.refresh-expiration}")
    private Long refreshExpiration;


    private String buildKey(String email, String deviceId) {

        return "refresh:" + email + ":" + deviceId;
    }

    public void save(String email, String deviceId, String refreshToken) {

        redisTemplate.opsForValue().set(
                buildKey(email, deviceId),
                refreshToken,
                Duration.ofMillis(refreshExpiration)
        );
    }

    public String find(String email, String deviceId) {

        return redisTemplate.opsForValue().get(buildKey(email, deviceId));
    }

    public void delete(String email, String deviceId) {

        redisTemplate.delete(buildKey(email, deviceId));
    }

    public void deleteAll(String email) {

        ScanOptions options = ScanOptions.scanOptions()
                .match("refresh:" + escapeGlob(email) + ":*")
                .count(100)
                .build();

        List<String> keys = new ArrayList<>();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {

            while (cursor.hasNext()) {

                keys.add(cursor.next());
            }
        }

        if (!keys.isEmpty()) {

            redisTemplate.delete(keys);
        }
    }

    private static String escapeGlob(String s) {

        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {

            if ("*?[]\\".indexOf(c) >= 0) {

                sb.append("\\");
            }
            sb.append(c);
        }

        return sb.toString();
    }
}