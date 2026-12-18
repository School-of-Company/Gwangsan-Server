package team.startup.gwangsan.adapter.web.admin.dto.request;

import jakarta.validation.constraints.NotNull;

// 0광산 거절은 AdjustGwangsanService 가 맡는다(INVALID_GWANGSAN_ADJUSTMENT 메시지를 내려주기 위해).
public record AdjustGwangsanRequest(
        @NotNull Integer gwangsan
) {
}
