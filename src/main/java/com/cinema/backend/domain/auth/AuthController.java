/***
 * 프론트엔드의 API 요청에 따라 LoginService.java의 서비스 메서드를 호출하는 컨트롤러 클래스
 * 작성이력
 * -2026-09-11: 파일 생성 및 작성
 * -2026-10-15: logout() 메서드에서 호출하는 authService.logout() 메서드 인자로 입력할 email을
 *              logoutRequest에서 꺼내 오는 것이 아니라 @AuthenticationPrincipal로 직접 받도록 수정
 * -2026-11-15: logout() 메서드 호출 시 Refresh Token을 초기화하기 위해
 *              Refresh Token이 포함되어 있는 쿠키 수명을 0으로 설정(쿠키 삭제)하는 설계 반영 및
 *              login()/logout() 메서드에서 공통적으로 사용하게 된
 *              쿠키 생성 과정을 createRefreshTokenCookie() 메서드로 모듈화
 * -2026-12-17: requestPasswordReset(), confirmPasswordReset() 메서드 및 관련 필드 추가
 * -2026-12-18: 아이디 찾기 요청을 위한 requestFindEmail() 메서드 및 관련 필드 추가
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.auth.dto.*;
import com.cinema.backend.domain.member.RecoveryEmailService;
import com.cinema.backend.domain.member.dto.RecoveryEmailRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/auths")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final RecoveryEmailService recoveryEmailService;

    @Value("${jwt.refresh-expiration}")
    private Long refreshExpiration;

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @RequestBody LoginRequest loginRequest,
            HttpServletResponse response
    ) {
        LoginResponse loginResponse = authService.login(
                loginRequest.getEmail(),
                loginRequest.getPassword(),
                loginRequest.getDeviceId());

        ResponseCookie cookie = createRefreshTokenCookie(
                loginResponse.getRefreshToken(),
                Duration.ofMillis(refreshExpiration)
        );

        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(new LoginResponse(loginResponse.getAccessToken(), loginResponse.getNickname()));
    }

    @PostMapping("/reissue")
    public ResponseEntity<String> reissue(
            @CookieValue("refreshToken") String refreshToken,
            @RequestBody ReissueRequest request
    ) {

        return ResponseEntity.ok(
                authService.reissueAccessToken(
                        refreshToken,
                        request.getDeviceId()
                )
        );
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestBody LogoutRequest logoutRequest,
            @AuthenticationPrincipal String email,
            HttpServletResponse response
    ) {

        authService.logout(email, logoutRequest.getDeviceId());

        ResponseCookie cookie = createRefreshTokenCookie("", Duration.ZERO);

        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok().build();
    }

    @PostMapping("/password-reset")
    public ResponseEntity<Void> requestPasswordReset(
            @Valid @RequestBody PasswordResetRequest request
    ) {

        passwordResetService.requestReset(request.getEmail());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password-reset/confirm")
    public ResponseEntity<Void> confirmPasswordReset(
            @Valid @RequestBody PasswordResetConfirmRequest request
    ) {

        passwordResetService.confirmReset(request.getEmail(), request.getCode(), request.getNewPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/find-email")
    public ResponseEntity<Void> requestFindEmail(
            @Valid @RequestBody RecoveryEmailRequest request
    ) {

        recoveryEmailService.requestRegisteredEmails(request.getRecoveryEmail());
        return ResponseEntity.noContent().build();
    }

    private ResponseCookie createRefreshTokenCookie(String value, Duration maxAge) {

        return ResponseCookie.from("refreshToken", value)
                .httpOnly(true)
                .secure(false) // 배포 시 true로 변경
                .sameSite("Lax")
                .path("/api/auths")
                .maxAge(maxAge)
                .build();
    }
}
