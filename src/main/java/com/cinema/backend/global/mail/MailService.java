/***
 * 이메일 발송을 담당하는 클래스
 * 작성이력
 * -2026-12-10: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.mail;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    private final JavaMailSender mailSender;

    @Value("${cinema.mail.from}")
    private String from;

    public void send(String to, String subject, String text) {

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {

            mailSender.send(message);
        } catch (MailException e) {

            log.warn("메일 발송 실패: to={}", maskEmail(to), e);
            throw e;
        }
    }

    private static String maskEmail(String email) {

        if (email == null) {

            return "***";
        }

        String[] result = email.split("@");
        String maskedEmail;

        switch (result.length) {

            case 1:

                if (result[0].length() > 2) {

                    String maskPart = "*".repeat(result[0].length() - 2);
                    maskedEmail = result[0].substring(0, 2) + maskPart;
                } else {

                    maskedEmail = "*".repeat(result[0].length());
                }
                break;

            case 2:
                String localPart = result[0];
                String domainPart = result[1];

                if (localPart.length() > 2) {

                    String maskPart = "*".repeat(localPart.length() - 2);
                    localPart = localPart.substring(0, 2) + maskPart;
                } else {

                    localPart = "*".repeat(localPart.length());
                }

                maskedEmail = localPart + "@" + domainPart;
                break;

            default:
                maskedEmail = "*".repeat(email.length());
                break;
        }
        return maskedEmail;
    }
}
