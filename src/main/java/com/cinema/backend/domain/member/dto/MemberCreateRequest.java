/***
 * MemberController.java에서의 MemberCreate 요청을 객체화하는 클래스
 * 작성이력
 * -2026-09-10: 파일 생성 및 작성
 * -2026-12-09: 입력값 규칙 검증 추가
 ***/
package com.cinema.backend.domain.member.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class MemberCreateRequest {

    @NotBlank(message = "이메일을 입력해 주세요.")
    @Email(message = "이메일 형식이 올바르지 않습니다.")
    @Size(max = 100, message = "이메일은 100자 이하로 입력해 주세요.")
    private String email;

    @NotBlank(message = "비밀번호를 입력해 주세요.")
    @Size(min = 8, max = 64, message = "비밀번호는 8 ~ 64자로 입력해 주세요.")
    @Pattern(regexp = "[!-~]*", message = "비밀번호는 공백 없이 영문, 숫자, 특수문자만 사용할 수 있습니다.")
    @Pattern(
            regexp = "(?=.*[A-Za-z])(?=.*[0-9]).*|(?=.*[A-Za-z])(?=.*[^A-Za-z0-9]).*|(?=.*[0-9])(?=.*[^A-Za-z0-9]).*",
            message = "비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요."
    )
    private String password;

    @NotBlank(message = "닉네임을 입력해 주세요.")
    private String nickname;

    public MemberCreateRequest(String email, String password, String nickname) {

        this.email = email;
        this.password = password;
        this.nickname = nickname;
    }
}
