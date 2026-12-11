/***
 * 회원 가입이 완료되었음을 알리는 이벤트
 * 가입 트랜잭션이 커밋된 뒤 인증 코드 메일 발송에 사용(D-61)
 * 작성이력
 * -2026-12-11: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member;

public record MemberSignedUpEvent(String email) {


}
