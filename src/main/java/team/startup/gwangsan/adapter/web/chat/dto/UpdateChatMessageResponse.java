package team.startup.gwangsan.adapter.web.chat.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.time.LocalDateTime;

// messageId: 채팅 서버 snowflake ID가 JS 안전 정수를 넘어 문자열로 내려보냄
public record UpdateChatMessageResponse(@JsonSerialize(using = ToStringSerializer.class) Long messageId, Long roomId, String content, LocalDateTime editedAt) {
}
