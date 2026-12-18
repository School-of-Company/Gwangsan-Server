package team.startup.gwangsan.application.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.chat.port.in.ChatRoomIdsQuery;
import team.startup.gwangsan.application.chat.port.out.ChatRoomListPort;
import team.startup.gwangsan.domain.common.ActorContext;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatRoomIdsService implements ChatRoomIdsQuery {

    private final ChatRoomListPort roomListPort;

    @Override
    @Transactional(readOnly = true)
    public List<Long> query(ActorContext actor) {
        return roomListPort.findVisibleRoomIds(actor.memberId());
    }
}
