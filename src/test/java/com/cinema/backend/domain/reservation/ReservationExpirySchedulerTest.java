/***
 * ReservationExpiryScheduler.java(expireOverdueReservations)의 건별 예외 격리 · now 전달을 검증하는
 * 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 7-4 만료 스케줄러 테스트 작성 (RefreshTokenServiceTest.java 구조 참고 — mock() + 생성자 직접 주입)
 * - ReservationExpiryService는 Mockito mock()으로 대체해 건별 호출 여부 · 인자만 검증한다(실제 만료 로직은
 *   ReservationExpiryTest.java의 통합 테스트 대상).
 * 작성이력
 * -2027-01-01: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReservationExpirySchedulerTest {

    private ReservationExpiryService reservationExpiryService;
    private ReservationExpiryScheduler scheduler;

    @BeforeEach
    void setUp() {

        reservationExpiryService = mock(ReservationExpiryService.class);
        scheduler = new ReservationExpiryScheduler(reservationExpiryService);
    }

    @Test
    @DisplayName("대상 id 중 하나의 expireOne()이 RuntimeException을 던져도 나머지 대상은 모두 처리되고, " +
            "예외는 스케줄러 메서드 밖으로 나가지 않는다")
    void expireOverdueReservations_oneTargetThrows_continuesWithRemainingTargetsWithoutPropagating() {

        when(reservationExpiryService.findExpiryTargetIds(any())).thenReturn(List.of(1L, 2L, 3L));
        when(reservationExpiryService.expireOne(eq(1L), any())).thenReturn(true);
        when(reservationExpiryService.expireOne(eq(2L), any())).thenThrow(new RuntimeException("처리 실패"));
        when(reservationExpiryService.expireOne(eq(3L), any())).thenReturn(true);

        scheduler.expireOverdueReservations();

        verify(reservationExpiryService, times(1)).expireOne(eq(1L), any());
        verify(reservationExpiryService, times(1)).expireOne(eq(2L), any());
        verify(reservationExpiryService, times(1)).expireOne(eq(3L), any());
    }

    @Test
    @DisplayName("대상 조회(findExpiryTargetIds)와 모든 expireOne() 호출에 같은 now가 전달된다")
    void expireOverdueReservations_passesSameNowToTargetLookupAndEveryExpireOne() {

        when(reservationExpiryService.findExpiryTargetIds(any())).thenReturn(List.of(1L, 2L));
        when(reservationExpiryService.expireOne(any(), any())).thenReturn(true);

        scheduler.expireOverdueReservations();

        var findNowCaptor = forClass(LocalDateTime.class);
        verify(reservationExpiryService).findExpiryTargetIds(findNowCaptor.capture());

        var expireNowCaptor = forClass(LocalDateTime.class);
        verify(reservationExpiryService, times(2)).expireOne(any(), expireNowCaptor.capture());

        LocalDateTime now = findNowCaptor.getValue();
        assertThat(expireNowCaptor.getAllValues()).containsExactly(now, now);
    }

    @Test
    @DisplayName("대상이 없으면 expireOne()을 호출하지 않는다")
    void expireOverdueReservations_noTargets_doesNotCallExpireOne() {

        when(reservationExpiryService.findExpiryTargetIds(any())).thenReturn(List.of());

        scheduler.expireOverdueReservations();

        verify(reservationExpiryService, never()).expireOne(any(), any());
    }
}
