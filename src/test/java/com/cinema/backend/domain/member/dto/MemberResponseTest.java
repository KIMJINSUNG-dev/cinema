/***
 * MemberResponse.java의 보조 이메일 응답 값(가린 값 · null)을 검증하는 단위 테스트(Spring · DB 없이 실행)를
 * 담당하는 클래스
 * [AI 초안] 보조 이메일 응답 값 테스트 작성
 * - Member는 RecoveryEmailServiceTest.java와 같이 mock()으로 대체함(protected 기본 생성자가 다른 패키지에서는
 *   접근되지 않으므로, 이 테스트가 확인하는 getRecoveryEmail()만 명시적으로 스텁함)
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member.dto;

import com.cinema.backend.domain.member.Member;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MemberResponseTest {

    @Test
    @DisplayName("보조 이메일 - 등록되어 있으면 가린 값으로 응답")
    void recoveryEmail_present_masksValue() {

        Member member = mock(Member.class);
        when(member.getRecoveryEmail()).thenReturn("basil@example.com");

        MemberResponse response = new MemberResponse(member);

        assertThat(response.getRecoveryEmail()).isEqualTo("ba***@example.com");
    }

    @Test
    @DisplayName("보조 이메일 - 등록되어 있지 않으면(null) null로 응답")
    void recoveryEmail_null_respondsNull() {

        Member member = mock(Member.class);
        when(member.getRecoveryEmail()).thenReturn(null);

        MemberResponse response = new MemberResponse(member);

        assertThat(response.getRecoveryEmail()).isNull();
    }

    @Test
    @DisplayName("보조 이메일 - 빈 값이면 null로 응답")
    void recoveryEmail_blank_respondsNull() {

        Member member = mock(Member.class);
        when(member.getRecoveryEmail()).thenReturn("");

        MemberResponse response = new MemberResponse(member);

        assertThat(response.getRecoveryEmail()).isNull();
    }
}
