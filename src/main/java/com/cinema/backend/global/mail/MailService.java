/***
 * 이메일 발송을 담당하는 클래스
 * 작성이력
 * -2026-12-10: 파일 생성 및 작성
 * -2026-12-18: maskEmail() 메서드를 EmailMaskUtil.java로 이동 및 기존 메서드 삭제
 ***/
package com.cinema.backend.global.mail;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import static com.cinema.backend.global.util.EmailMaskUtil.maskEmail;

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
}
