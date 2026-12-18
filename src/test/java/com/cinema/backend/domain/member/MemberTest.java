/***
 * Member.java의 이메일 · 닉네임 정규화 규칙을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 회원 이메일 · 닉네임 정규화(D-57 예정) 테스트 작성
 * 작성이력
 * -2026-11-24: 파일 생성 및 작성
 * -2026-12-09: updateNickname() 길이 규칙(D-60) 경계값 테스트 추가 [AI 초안]
 * -2026-12-18: updateRecoveryEmail() · clearRecoveryEmail() 테스트 추가 [AI 초안]
 ***/
package com.cinema.backend.domain.member;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MemberTest {

    private final Locale defaultLocale = Locale.getDefault();

    // 터키어 기본 Locale 테스트에서 바꾼 기본 Locale을 원복
    @AfterEach
    void restoreDefaultLocale() {

        Locale.setDefault(defaultLocale);
    }

    @Test
    @DisplayName("normalizeEmail - null이면 null")
    void normalizeEmail_null_returnsNull() {

        assertThat(Member.normalizeEmail(null)).isNull();
    }

    @Test
    @DisplayName("normalizeEmail - 앞뒤 공백 제거, 소문자로 변환")
    void normalizeEmail_trimsAndLowercases() {

        assertThat(Member.normalizeEmail(" A@B.Com ")).isEqualTo("a@b.com");
    }

    @Test
    @DisplayName("normalizeEmail - 기본 Locale이 터키어여도 로케일 비의존 소문자 변환")
    void normalizeEmail_turkishDefaultLocale_stillRootLocaleLowercase() {

        // 터키어 로케일에서 String.toLowerCase()를 쓰면 'I' -> 'ı'(점 없는 i)로 변환되는 문제가 있어,
        // normalizeEmail()이 Locale.ROOT를 명시해 이 문제를 피하는지 검증
        Locale.setDefault(new Locale("tr"));

        assertThat(Member.normalizeEmail("TITLE@X.COM")).isEqualTo("title@x.com");
    }

    @Test
    @DisplayName("updateNickname - 앞뒤 공백을 제거하고 저장")
    void updateNickname_trimsWhitespace() {

        Member member = new Member();

        member.updateNickname(" nick ");

        assertThat(member.getNickname()).isEqualTo("nick");
    }

    @Test
    @DisplayName("updateEmail - 정규화(trim · 소문자)해서 저장")
    void updateEmail_normalizesBeforeStoring() {

        Member member = new Member();

        member.updateEmail(" A@B.Com ");

        assertThat(member.getEmail()).isEqualTo("a@b.com");
    }

    @Test
    @DisplayName("updateNickname - 2자(최소 길이)면 통과")
    void updateNickname_minLength2_valid() {

        Member member = new Member();

        member.updateNickname("ab");

        assertThat(member.getNickname()).isEqualTo("ab");
    }

    @Test
    @DisplayName("updateNickname - 20자(최대 길이)면 통과")
    void updateNickname_maxLength20_valid() {

        Member member = new Member();
        String nickname = "a".repeat(20);

        member.updateNickname(nickname);

        assertThat(member.getNickname()).isEqualTo(nickname);
    }

    @Test
    @DisplayName("updateNickname - 1자면 길이 위반으로 실패")
    void updateNickname_length1_throwsException() {

        Member member = new Member();

        assertThatThrownBy(() -> member.updateNickname("a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("닉네임은 2 ~ 20자로 입력해 주세요.");
    }

    @Test
    @DisplayName("updateNickname - 21자면 길이 위반으로 실패")
    void updateNickname_length21_throwsException() {

        Member member = new Member();
        String nickname = "a".repeat(21);

        assertThatThrownBy(() -> member.updateNickname(nickname))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("닉네임은 2 ~ 20자로 입력해 주세요.");
    }

    @Test
    @DisplayName("updateNickname - 공백 제거 후 2자가 되면 trim된 값으로 저장")
    void updateNickname_trimmedResultAtMinLength_savesTrimmed() {

        Member member = new Member();

        member.updateNickname(" ab ");

        assertThat(member.getNickname()).isEqualTo("ab");
    }

    @Test
    @DisplayName("updateNickname - 공백 제거 후 1자가 되면 길이 위반으로 실패")
    void updateNickname_trimmedResultBelowMinLength_throwsException() {

        Member member = new Member();

        assertThatThrownBy(() -> member.updateNickname(" a "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("닉네임은 2 ~ 20자로 입력해 주세요.");
    }

    @Test
    @DisplayName("updateRecoveryEmail - 정규화(trim · 소문자)해서 저장")
    void updateRecoveryEmail_normalizesBeforeStoring() {

        Member member = new Member();

        member.updateRecoveryEmail(" A@B.Com ");

        assertThat(member.getRecoveryEmail()).isEqualTo("a@b.com");
    }

    @Test
    @DisplayName("updateRecoveryEmail - null이면 비워둘 수 없다는 메시지의 IllegalArgumentException")
    void updateRecoveryEmail_null_throwsException() {

        Member member = new Member();

        assertThatThrownBy(() -> member.updateRecoveryEmail(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("보조 이메일은 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("updateRecoveryEmail - 빈 값이면 비워둘 수 없다는 메시지의 IllegalArgumentException")
    void updateRecoveryEmail_blank_throwsException() {

        Member member = new Member();

        assertThatThrownBy(() -> member.updateRecoveryEmail(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("보조 이메일은 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("clearRecoveryEmail - 보조 이메일을 null로 변경")
    void clearRecoveryEmail_setsRecoveryEmailToNull() {

        Member member = new Member();
        member.updateRecoveryEmail("a@b.com");

        member.clearRecoveryEmail();

        assertThat(member.getRecoveryEmail()).isNull();
    }
}
