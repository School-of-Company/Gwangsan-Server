package team.startup.gwangsan.adapter.web.chat.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import team.startup.gwangsan.domain.chat.model.MessageType;
import team.startup.gwangsan.adapter.web.image.dto.GetImageResponse;

import java.time.LocalDateTime;
import java.util.List;

public record GetChatMessageDto(
        // 채팅 서버 snowflake ID가 JS 안전 정수를 넘어 문자열로 내려보냄
        @JsonSerialize(using = ToStringSerializer.class) Long messageId,
        Long roomId,
        String content,
        MessageType messageType,
        LocalDateTime createdAt,
        LocalDateTime editedAt,
        List<GetImageResponse> images,
        String senderNickname,
        Long senderId,
        boolean checked,
        boolean isMine
) {
}
