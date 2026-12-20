package team.startup.gwangsan.adapter.web.member.dto.request;

import jakarta.validation.constraints.NotBlank;

public record UpdateMyDongRequest(
        @NotBlank String dongName
) {}
