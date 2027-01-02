/***
 * ReservationService의 이메일 인증 여부 검사(온라인 예매 · 본인 취소 전용, D-61 보완) 통합 테스트를 담당하는 클래스
 * [AI 초안] 이메일 인증 여부 검사(D-61 보완) 테스트 작성
 * - ReservationConditionTest.java · ReservationLookupCancelTest.java · ReservationBoxOfficeTest.java와 같은
 *   설정 · 데이터 준비 방식(영화 · 상영관 · 좌석 등급 · 좌석 · 상영 일정을 setUp()에서 준비)
 * 작성이력
 * -2026-12-15: 파일 생성 및 작성
 * -2026-12-23: 7-1(결제 엔티티 · 온라인 예약 PENDING 전환)에 따라, 총액이 0보다 큰 온라인 예약은
 *              생성 직후 CONFIRMED가 아니라 PENDING이므로 두 성공 시나리오의 상태 기대값 수정
 *              (매표소 경로는 그대로 즉시 CONFIRMED라 변경하지 않음) [AI 초안]
 * -2027-01-02: 7-5(예매 취소 시 환불, D-64)에 따라 취소 호출을 ReservationService의 옛 메서드에서
 *              ReservationCancelService의 같은 이름 메서드로 이관(기대 결과는 그대로임) [AI 초안]
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.TestcontainersConfiguration;
import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.domain.member.MemberService;
import com.cinema.backend.domain.movie.MovieService;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.domain.screen.ScreenService;
import com.cinema.backend.domain.screen.SeatGradeService;
import com.cinema.backend.domain.screen.SeatService;
import com.cinema.backend.domain.showtime.ShowtimeService;
import com.cinema.backend.global.exception.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class ReservationEmailVerificationTest {

    @Autowired private ReservationService reservationService;
    @Autowired private ReservationCancelService reservationCancelService;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationSeatRepository reservationSeatRepository;
    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private SeatGradeService seatGradeService;
    @Autowired private SeatService seatService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;

    private Long screenId;
    private Long gradeId;
    private Long showtimeId; // 활성화된 상영 일정 (2099-01-01 13:00)

    private String unverifiedEmail;
    private Long unverifiedMemberId;
    private String verifiedEmail;
    private String staffEmail;

    @BeforeEach
    void setUp() {

        Long movieId = movieService.createMovie("이메일인증 테스트 영화", null, null, null, 120).getId();
        movieService.updateMovie(movieId, "이메일인증 테스트 영화", null, "SHOWING", "ACTIVE", null, null, 120);

        screenId = createActiveScreen("이메일인증 테스트관");

        gradeId = seatGradeService.createSeatGrade("이메일인증-일반", 10000, null).getId();

        showtimeId = showtimeService.createShowtime(movieId, screenId, at(1, 13, 0)).getId();
        showtimeService.updateShowtimeStatus(showtimeId, "ACTIVE");

        // 미인증 회원 (createMember() 직후 기본값 그대로, emailVerified = false)
        unverifiedEmail = "emailverify-unverified@test.com";
        unverifiedMemberId = memberService.createMember(unverifiedEmail, "password1234", "미인증회원").getId();

        // 인증 완료 회원 (대조군 · "남의 예약" 준비용)
        verifiedEmail = "emailverify-verified@test.com";
        memberService.createMember(verifiedEmail, "password1234", "인증완료회원");
        verifyEmail(verifiedEmail);

        // 매표소 예약 처리 직원 (ReservationBoxOfficeTest와 같은 준비 방식)
        staffEmail = "emailverify-staff@test.com";
        Long staffId = memberService.createMember(staffEmail, "password1234", "이메일인증직원").getId();
        memberService.updateMember(staffId, "이메일인증직원", "STAFF", false);
    }

    @Test
    @DisplayName("온라인 예매: 미인증 회원이 예매하면 거부되고(403), 예약이 생성되지 않아 좌석은 그대로 예매 가능하다")
    void createOnlineReservation_unverifiedMember_rejectedAndSeatStaysAvailable() {

        Long seatId = createSeat("A", 1);

        assertThatThrownBy(() -> reservationService.createOnlineReservation(
                unverifiedEmail, showtimeId, List.of(seatId)))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("이메일 인증 후 예매할 수 있습니다.");

        assertThat(reservationRepository.count()).isZero();
        assertThat(reservationSeatRepository.existsByShowtimeIdAndSeatIdAndActiveTrue(showtimeId, seatId)).isFalse();

        // 좌석이 실제로 예매 가능한 상태인지, 인증된 회원으로 같은 좌석을 예매해 직접 증명한다
        ReservationResponse response = reservationService.createOnlineReservation(
                verifiedEmail, showtimeId, List.of(seatId));
        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);
    }

    @Test
    @DisplayName("본인 취소: 미인증 회원이 취소하면 거부되고(403), 예약 상태는 그대로다")
    void cancelMyReservation_unverifiedMember_rejectedAndReservationStaysConfirmed() {

        Long seatId = createSeat("B", 1);
        Long resId = reservationService.createBoxOfficeMemberReservation(
                staffEmail, unverifiedMemberId, showtimeId, List.of(seatId)).getId();

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(unverifiedEmail, resId))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("이메일 인증 후 취소할 수 있습니다.");

        Reservation reservation = reservationRepository.findById(resId).orElseThrow();
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);
    }

    @Test
    @DisplayName("본인 취소: 미인증 회원이 남의 예약 번호로 취소를 시도하면, 소유권 오류가 아니라 이메일 인증 오류(403)가 먼저 발생한다")
    void cancelMyReservation_unverifiedMemberCancelingOthersReservation_rejectedByEmailCheckFirst() {

        Long seatId = createSeat("C", 1);
        Long othersResId = reservationService.createOnlineReservation(
                verifiedEmail, showtimeId, List.of(seatId)).getId();

        // 소유권 검사까지 갔다면 AccessDeniedException("권한이 없습니다.")가 나야 하지만,
        // 이메일 인증 검사가 더 먼저이므로 ForbiddenException이 발생해야 한다
        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(unverifiedEmail, othersResId))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("이메일 인증 후 취소할 수 있습니다.");
    }

    @Test
    @DisplayName("대리 예약: 직원이 미인증 회원을 대신 예매하면 성공한다 (매표소 처리는 이메일 인증을 검사하지 않음)")
    void createBoxOfficeMemberReservation_unverifiedTargetMember_success() {

        Long seatId = createSeat("D", 1);

        ReservationResponse response = reservationService.createBoxOfficeMemberReservation(
                staffEmail, unverifiedMemberId, showtimeId, List.of(seatId));

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);
        assertThat(response.getChannel()).isEqualTo(Reservation.Channel.BOX_OFFICE);
    }

    @Test
    @DisplayName("고객 목록: 미인증 회원도 본인 예매 목록을 조회할 수 있다 (조회는 이메일 인증을 검사하지 않음)")
    void findMyReservations_unverifiedMember_success() {

        Long seatId = createSeat("E", 1);
        Long resId = reservationService.createBoxOfficeMemberReservation(
                staffEmail, unverifiedMemberId, showtimeId, List.of(seatId)).getId();

        Page<ReservationResponse> page = reservationService.findMyReservations(
                unverifiedEmail, PageRequest.of(0, 10));

        assertThat(page.getContent())
                .extracting(ReservationResponse::getId)
                .containsExactly(resId);
    }

    @Test
    @DisplayName("고객 단건: 미인증 회원도 본인 예매를 조회할 수 있다 (조회는 이메일 인증을 검사하지 않음)")
    void findMyReservation_unverifiedMember_success() {

        Long seatId = createSeat("F", 1);
        Long resId = reservationService.createBoxOfficeMemberReservation(
                staffEmail, unverifiedMemberId, showtimeId, List.of(seatId)).getId();

        ReservationResponse response = reservationService.findMyReservation(unverifiedEmail, resId);

        assertThat(response.getId()).isEqualTo(resId);
    }

    @Test
    @DisplayName("온라인 예매: 인증 완료 회원이 예매하면 성공한다 (대조)")
    void createOnlineReservation_verifiedMember_success() {

        Long seatId = createSeat("G", 1);

        ReservationResponse response = reservationService.createOnlineReservation(
                verifiedEmail, showtimeId, List.of(seatId));

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);
        assertThat(response.getChannel()).isEqualTo(Reservation.Channel.ONLINE);
    }

    // 테스트용 상영관 생성: 생성 시 CLOSED이므로 ACTIVE로 변경 (ReservationConditionTest와 같은 방식)
    private Long createActiveScreen(String name) {

        Long id = screenService.createScreen(name).getId();
        screenService.updateScreen(id, name, "ACTIVE");
        return id;
    }

    private Long createSeat(String row, int column) {

        return seatService.createSeat(screenId, gradeId, row, column, null).getId();
    }

    // 생성 직후 이메일 인증 완료 상태로 변경 (D-61 보완)
    private void verifyEmail(String email) {

        Member member = memberRepository.findByEmail(email);
        member.updateEmailVerified(true);
        memberRepository.save(member);
    }

    // 2099년 기준 시각 (엔티티가 과거 시각을 거부하므로 먼 미래 날짜 사용, ReservationConditionTest와 같은 방식)
    private LocalDateTime at(int day, int hour, int minute) {

        return LocalDateTime.of(2099, 1, day, hour, minute);
    }
}
