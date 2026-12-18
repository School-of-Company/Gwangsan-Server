package team.startup.gwangsan.adapter.web.chat.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import team.startup.gwangsan.domain.chat.model.MessageType;

import java.time.LocalDateTime;

public record GetRoomsResponse(
        Long roomId,
        GetRoomMemberResponse member,
        // 채팅 서버 snowflake ID가 JS 안전 정수를 넘어 문자열로 내려보냄
        @JsonSerialize(using = ToStringSerializer.class) Long messageId,
        String lastMessage,
        MessageType lastMessageType,
        LocalDateTime lastMessageTime,
        Long unreadMessageCount,
        GetRoomProductDto product
) {
}
