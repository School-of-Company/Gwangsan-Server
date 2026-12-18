package team.startup.gwangsan.application.chat.port.in;

import team.startup.gwangsan.domain.common.ActorContext;

import java.util.List;

/** 채팅 서버가 소켓 연결·방 참여 검증에 쓰는, 본인이 참여 중인 활성·미숨김 방 ID 목록 조회. */
public interface ChatRoomIdsQuery {
    List<Long> query(ActorContext actor);
}
