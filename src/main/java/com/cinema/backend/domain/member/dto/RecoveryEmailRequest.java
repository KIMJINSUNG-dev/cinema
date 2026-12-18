/***
 * MemberController.java에서의 confirmRecoveryEmail 요청을 객체화하는 클래스
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class RecoveryEmailRequest {

    @NotBlank(message = "보조 이메일을 입력해 주세요.")
    @Email(message = "보조 이메일 형식이 올바르지 않습니다.")
    @Size(max = 100, message = "보조 이메일은 100자 이하로 입력해 주세요.")
    private String recoveryEmail;

    public RecoveryEmailRequest(String recoveryEmail) {

        this.recoveryEmail = recoveryEmail;
    }
}
