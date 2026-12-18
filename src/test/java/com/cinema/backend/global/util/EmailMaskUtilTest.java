/***
 * EmailMaskUtil.java의 이메일 마스킹 규칙을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 이메일 마스킹 유틸 테스트 작성
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.cinema.backend.global.util.EmailMaskUtil.maskEmail;
import static org.assertj.core.api.Assertions.assertThat;

class EmailMaskUtilTest {

    @Test
    @DisplayName("maskEmail - null이면 \"***\"")
    void maskEmail_null_returnsTripleAsterisk() {

        assertThat(maskEmail(null)).isEqualTo("***");
    }

    @Test
    @DisplayName("maskEmail - 일반 주소는 '@' 앞부분의 앞 2자만 남기고 나머지를 가림")
    void maskEmail_normalAddress_masksLocalPartKeepingFirstTwoChars() {

        assertThat(maskEmail("basil@example.com")).isEqualTo("ba***@example.com");
    }

    @Test
    @DisplayName("maskEmail - '@' 앞부분이 2자 이하면 전체를 가림")
    void maskEmail_localPartAtMostTwoChars_masksEntireLocalPart() {

        assertThat(maskEmail("ab@example.com")).isEqualTo("**@example.com");
    }

    @Test
    @DisplayName("maskEmail - '@'가 없는 문자열이면 앞 2자만 남기고 나머지를 가림")
    void maskEmail_noAtSign_masksKeepingFirstTwoChars() {

        assertThat(maskEmail("nomailhere")).isEqualTo("no********");
    }

    @Test
    @DisplayName("maskEmail - '@'가 2개 이상이면 전체 문자열을 가림")
    void maskEmail_multipleAtSigns_masksEntireString() {

        assertThat(maskEmail("a@b@c")).isEqualTo("*****");
    }
}
