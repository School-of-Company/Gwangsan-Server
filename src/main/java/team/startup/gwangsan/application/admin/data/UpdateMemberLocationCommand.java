package team.startup.gwangsan.application.admin.data;

import team.startup.gwangsan.domain.common.ActorContext;

public record UpdateMemberLocationCommand(
        ActorContext actor,
        Long memberId,
        String dongName,
        Integer placeId
) {
}
