/***
 * Reservation.java 엔티티 데이터 중 만료 처리 대상을 선택하여
 * ReservationExpiryService의 만료 처리 메서드를 호출하는 스케줄러 컴포넌트 클래스
 * 매 건이 별도의 트랜잭션으로 작동하여야 하고 한 건의 트랜잭션이 나머지 건을 롤백하지 않아야 하므로
 * 이 클래스에서는 트랜잭션을 걸지 않음
 * 작성이력
 * -2027-01-01: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class ReservationExpiryScheduler {

    private final ReservationExpiryService reservationExpiryService;

    @Scheduled(fixedDelayString = "${cinema.reservation.expiry-delay-ms}")
    public void expireOverdueReservations() {

        LocalDateTime now = LocalDateTime.now();
        List<Long> targetIds = reservationExpiryService.findExpiryTargetIds(now);

        int expireCount = 0;
        int skipCount = 0;
        int failCount = 0;

        for (Long targetId : targetIds) {

            try {

                if (reservationExpiryService.expireOne(targetId, now)) {

                    expireCount++;
                } else {

                    skipCount++;
                }
            } catch (RuntimeException e) {

                log.error("예약 만료 처리 실패, 예약 id: {}", targetId, e);
                failCount++;
            }
        }

        if (expireCount + skipCount + failCount > 0) {

            log.info("예약 만료 처리: 만료 {}건, 건너뜀 {}건, 실패 {}건", expireCount, skipCount, failCount);
        }
    }
}
