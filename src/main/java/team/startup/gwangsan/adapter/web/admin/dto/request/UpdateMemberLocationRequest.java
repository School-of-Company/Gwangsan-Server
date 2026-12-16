package team.startup.gwangsan.adapter.web.admin.dto.request;

// 빈 요청 검증은 UpdateMemberLocationService 가 맡는다(INVALID_MEMBER_LOCATION_UPDATE 메시지를 내려주기 위해).
public record UpdateMemberLocationRequest(
        String dongName,
        Integer placeId
) {
}
