/***
 * 이메일 마스킹을 담당하는 공통 유틸 클래스
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.util;

public final class EmailMaskUtil {

    private EmailMaskUtil() {

        // 객체 생성 방지용 private 기본 생성자
    }

    public static String maskEmail(String email) {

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
