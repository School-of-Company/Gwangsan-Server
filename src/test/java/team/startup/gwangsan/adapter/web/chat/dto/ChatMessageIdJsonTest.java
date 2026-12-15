package team.startup.gwangsan.adapter.web.chat.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import team.startup.gwangsan.domain.chat.model.MessageType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@JsonTest
@ContextConfiguration(classes = ChatMessageIdJsonTest.JsonConfig.class)
class ChatMessageIdJsonTest {

    @Configuration(proxyBeanMethods = false)
    static class JsonConfig {
    }

    // Number.MAX_SAFE_INTEGER(9007199254740991)를 넘는 채팅 서버 snowflake ID
    private static final long SNOWFLAKE_ID = 390793646921744384L;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode serialize(Object value) throws Exception {
        return objectMapper.readTree(objectMapper.writeValueAsString(value));
    }

    @Nested
    @DisplayName("채팅 응답의 messageId는")
    class Describe_messageId {

        @Test
        @DisplayName("메시지 조회 응답에서 정밀도를 잃지 않는 문자열로 직렬화된다")
        void it_serializes_chat_message_id_as_string() throws Exception {
            var dto = new GetChatMessageDto(SNOWFLAKE_ID, 1L, "내용", MessageType.TEXT, null, null,
                    List.of(), "닉네임", 2L, false, true);

            JsonNode json = serialize(dto);

            assertThat(json.get("messageId").isTextual()).isTrue();
            assertThat(json.get("messageId").textValue()).isEqualTo("390793646921744384");
            assertThat(json.get("roomId").isNumber()).isTrue();
        }

        @Test
        @DisplayName("채팅방 목록 응답에서 문자열로 직렬화된다")
        void it_serializes_room_list_message_id_as_string() throws Exception {
            var response = new GetRoomsResponse(1L, null, SNOWFLAKE_ID, null, null, null, 0L, null);

            assertThat(serialize(response).get("messageId").textValue()).isEqualTo("390793646921744384");
        }

        @Test
        @DisplayName("메시지 수정 응답에서 문자열로 직렬화된다")
        void it_serializes_updated_message_id_as_string() throws Exception {
            var response = new UpdateChatMessageResponse(SNOWFLAKE_ID, 1L, "수정", null);

            assertThat(serialize(response).get("messageId").textValue()).isEqualTo("390793646921744384");
        }

        @Test
        @DisplayName("마지막 메시지가 없으면 null로 유지된다")
        void it_keeps_null_message_id() throws Exception {
            var response = new GetRoomsResponse(1L, null, null, null, null, null, 0L, null);

            assertThat(serialize(response).get("messageId").isNull()).isTrue();
        }
    }

    @Nested
    @DisplayName("읽음 처리 요청의 lastMessageId는")
    class Describe_lastMessageId {

        @Test
        @DisplayName("앱이 응답에서 받은 문자열 ID로 보내도 정밀도 손실 없이 Long으로 읽힌다")
        void it_reads_string_last_message_id() throws Exception {
            var request = objectMapper.readValue(
                    "{\"roomId\":12,\"lastMessageId\":\"390793646921744384\"}", UpdateMessageCheckedRequest.class);

            assertThat(request.lastMessageId()).isEqualTo(SNOWFLAKE_ID);
        }
    }
}
