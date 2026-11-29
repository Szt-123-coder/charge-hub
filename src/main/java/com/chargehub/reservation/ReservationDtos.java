package com.chargehub.reservation;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public final class ReservationDtos {

    private ReservationDtos() {
    }

    public record ReserveRequest(@NotNull Long chargerId) {
    }

    public record ReservationVO(String reservationNo, Long chargerId, String chargerCode, Long stationId,
                                String status, LocalDateTime expireAt, LocalDateTime createdAt) {
    }
}
