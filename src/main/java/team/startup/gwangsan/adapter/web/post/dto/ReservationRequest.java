package team.startup.gwangsan.adapter.web.post.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record ReservationRequest(
        @NotNull Long roomId,
        // 약속 일시를 정하지 않고 예약만 걸 수 있다. 장소는 필수
        LocalDateTime scheduledAt,
        @NotNull @Size(max = 100) String placeName,
        @NotNull @Size(max = 255) String address,
        @NotNull Double latitude,
        @NotNull Double longitude
) {
}
