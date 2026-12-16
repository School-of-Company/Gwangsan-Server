package team.startup.gwangsan.adapter.web.admin.dto.request;

import jakarta.validation.constraints.AssertTrue;

public record UpdateMemberLocationRequest(
        String dongName,
        Integer placeId
) {
    @AssertTrue
    public boolean isLocationPresent() {
        return (dongName != null && !dongName.isBlank()) || placeId != null;
    }
}
