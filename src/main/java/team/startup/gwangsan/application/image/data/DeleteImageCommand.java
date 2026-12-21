package team.startup.gwangsan.application.image.data;

import team.startup.gwangsan.domain.common.ActorContext;

public record DeleteImageCommand(ActorContext actor, Long imageId) {
}
