/***
 * 회원가입 커밋 후 인증 코드 발송을 비동기로 수행하는 리스너 클래스
 * 작성이력
 * -2026-12-14: 파일 생성 및 작성
 * -2026-12-15: 메일 발송 실패(MailException) 처리 추가 — 비동기 기본 처리기의 ERROR 중복 기록 방지
 ***/
package com.cinema.backend.domain.auth;

import com.cinema.backend.domain.member.MemberSignedUpEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class MemberSignedUpEventListener {

    private final EmailVerificationService emailVerificationService;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(MemberSignedUpEvent event) {

        try {

            emailVerificationService.sendCode(event.email());
        } catch (MailException e) {

            // MailService가 가린 이메일로 이미 WARN 로그가 남기 때문에
            // 중복 기록을 방지하기 위해 예외 처리
        }
    }
}
