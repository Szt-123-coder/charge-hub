package com.chargehub.station;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

public final class StationDtos {

    private StationDtos() {
    }

    /** 附近站点列表项 */
    public record NearbyStationVO(Long id, String name, String address, double distanceKm,
                                  long dcIdle, long dcTotal, long acIdle, long acTotal) {
    }

    public record PriceVO(String periodType, LocalTime startTime, LocalTime endTime,
                          BigDecimal electricityPrice, BigDecimal servicePrice) {
    }

    public record ChargerVO(Long id, String code, String type, BigDecimal powerKw, String status) {
        public static ChargerVO of(Charger c) {
            return new ChargerVO(c.getId(), c.getCode(), c.getType(), c.getPowerKw(), c.getStatus());
        }
    }

    public record StationDetailVO(Long id, String name, String city, String address, BigDecimal longitude,
                                  BigDecimal latitude, boolean open, List<PriceVO> prices,
                                  List<ChargerVO> chargers) {
    }

    public record CreateStationRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Size(max = 30) String city,
            @NotBlank @Size(max = 200) String address,
            @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
            @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
            @NotNull Long pricePlanId,
            @Valid List<CreateChargerRequest> chargers) {
    }

    public record CreateChargerRequest(
            @NotBlank @Size(max = 30) String code,
            @NotBlank @Pattern(regexp = "DC|AC") String type,
            @NotNull @DecimalMin("3.0") @DecimalMax("600.0") BigDecimal powerKw) {
    }
}
