/***
 * MemberController.java에서의 verifyRecoveryEmail 요청을 객체화하는 클래스
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class RecoveryEmailConfirmRequest {

    @NotBlank(message = "인증 코드를 입력해 주세요.")
    @Pattern(regexp = "\\d{6}", message = "인증 코드는 숫자 6자리로 입력해 주세요.")
    private String code;

    public RecoveryEmailConfirmRequest(String code) {

        this.code = code;
    }
}
