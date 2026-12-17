/***
 * RefreshTokenService.java의 특정 이메일의 모든 Refresh Token 삭제(deleteAll)를 검증하는 단위 테스트
 * (Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 비밀번호 재설정 시 전체 로그아웃(deleteAll) 테스트 작성
 * - RedisTemplate<String, String>은 Mockito mock()으로 대체, EmailVerificationServiceTest.java와 같은 방식으로
 *   생성자에 직접 주입
 * - redisTemplate.scan()이 반환하는 Cursor<String>도 mock()으로 대체해 hasNext() · next() 순서를 스텁함
 * - ScanOptions는 equals()를 구현하지 않으므로, ArgumentCaptor로 캡처해 getPattern()의 값을 직접 비교함
 * 작성이력
 * -2026-12-17: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefreshTokenServiceTest {

    private static final String EMAIL = "minji@example.com";

    private RedisTemplate<String, String> redisTemplate;
    private RefreshTokenService refreshTokenService;

    @BeforeEach
    void setUp() {

        redisTemplate = mock(RedisTemplate.class);
        refreshTokenService = new RefreshTokenService(redisTemplate);
    }

    // scan()이 반환할 Cursor를 키 목록으로부터 만듦(hasNext() · next()가 실제 Iterator처럼 목록을 그대로 따라감)
    @SuppressWarnings("unchecked")
    private Cursor<String> cursorOf(List<String> keys) {

        Cursor<String> cursor = mock(Cursor.class);
        Iterator<String> iterator = keys.iterator();
        when(cursor.hasNext()).thenAnswer(invocation -> iterator.hasNext());
        when(cursor.next()).thenAnswer(invocation -> iterator.next());
        return cursor;
    }

    @Test
    @DisplayName("deleteAll - 일반 이메일이면 \"refresh:이메일:*\" 패턴으로 스캔하고, 찾은 키 목록으로 delete(Collection)가 1번 호출됨")
    void deleteAll_normalEmail_scansWithExpectedPatternAndDeletesFoundKeys() {

        List<String> foundKeys = List.of("refresh:" + EMAIL + ":device-1", "refresh:" + EMAIL + ":device-2");
        Cursor<String> cursor = cursorOf(foundKeys);
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(cursor);

        refreshTokenService.deleteAll(EMAIL);

        var optionsCaptor = forClass(ScanOptions.class);
        verify(redisTemplate, times(1)).scan(optionsCaptor.capture());
        assertThat(optionsCaptor.getValue().getPattern()).isEqualTo("refresh:" + EMAIL + ":*");

        var keysCaptor = forClass(Collection.class);
        verify(redisTemplate, times(1)).delete(keysCaptor.capture());
        assertThat(keysCaptor.getValue()).containsExactlyInAnyOrderElementsOf(foundKeys);
    }

    @Test
    @DisplayName("deleteAll - 특수 문자(*, ?, [, ], \\)가 섞인 이메일이면 각 특수 문자 앞에 \\가 붙은 패턴으로 스캔함")
    void deleteAll_emailWithGlobSpecialChars_scansWithEscapedPattern() {

        // 실제 이메일 값: a*b?[c]\d@example.com (백슬래시 1개가 "c]"와 "d" 사이에 포함됨)
        String specialEmail = "a*b?[c]\\d@example.com";
        // escapeGlob()이 "*?[]\" 각 글자 앞에 \를 붙인 결과(실제 패턴 문자열: refresh:a\*b\?\[c\]\\d@example.com:*)
        String expectedPattern = "refresh:a\\*b\\?\\[c\\]\\\\d@example.com:*";

        Cursor<String> cursor = cursorOf(List.of());
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(cursor);

        refreshTokenService.deleteAll(specialEmail);

        var optionsCaptor = forClass(ScanOptions.class);
        verify(redisTemplate, times(1)).scan(optionsCaptor.capture());
        assertThat(optionsCaptor.getValue().getPattern()).isEqualTo(expectedPattern);
    }

    @Test
    @DisplayName("deleteAll - 찾은 키가 없으면 delete()를 호출하지 않고, Cursor는 닫힘")
    void deleteAll_noKeysFound_doesNotDeleteAndClosesCursor() {

        Cursor<String> cursor = cursorOf(List.of());
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(cursor);

        refreshTokenService.deleteAll(EMAIL);

        verify(redisTemplate, never()).delete(any(Collection.class));
        verify(cursor, times(1)).close();
    }
}
