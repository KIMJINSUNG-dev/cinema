/***
 * 보조 이메일로 가입 이메일 찾기 메일 발송을 담당하는 클래스
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member;

import com.cinema.backend.global.mail.MailService;
import lombok.RequiredArgsConstructor;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class RecoveryEmailMailSender {

    private final MailService mailService;

    @Async
    public void sendRegisteredEmails(String recoveryEmail, List<String> memberEmails) {

        try {

            String emails = memberEmails.stream()
                    .map(email -> " - " + email)
                    .collect(Collectors.joining("\n"));

            mailService.send(
                    recoveryEmail,
                    "[Cinema] 가입 이메일 안내",
                    "이 주소를 보조 이메일로 등록한 Cinema 계정:\n"
                            + emails
                            + "\n비밀번호가 기억나지 않으면 비밀번호 재설정을 이용해 주세요."
                            + "\n요청한 적이 없다면 이 메일을 무시해 주세요."
            );
        } catch (MailException e) {
            
            // MailService가 가린 이메일로 이미 WARN 로그가 남기 때문에
            // 중복 기록을 방지하기 위해 예외 처리
        }
    }
}
