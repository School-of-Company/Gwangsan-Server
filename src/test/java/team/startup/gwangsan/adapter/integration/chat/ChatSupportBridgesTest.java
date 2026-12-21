package team.startup.gwangsan.adapter.integration.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.application.image.data.ImageSummary;
import team.startup.gwangsan.application.image.port.in.ImageQuery;
import team.startup.gwangsan.application.member.data.MemberAccount;
import team.startup.gwangsan.application.member.port.in.MemberAccountQuery;
import team.startup.gwangsan.application.notification.data.EnqueueChatPushCommand;
import team.startup.gwangsan.application.notification.port.in.EnqueueChatPushUseCase;
import team.startup.gwangsan.domain.image.exception.ImageNotFoundException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@DisplayName("chat 공개 Port 연결 adapter (image·notification·member) 단위 테스트")
class ChatSupportBridgesTest {

    @Nested
    @DisplayName("ChatImageBridge 는")
    class Describe_image {

        @Test
        @DisplayName("it_모두 있으면 ID→URL 을, 하나라도 없으면 기존 ImageNotFoundException 을 낸다")
        void it_requires_all_images() {
            ImageQuery images = mock(ImageQuery.class);
            when(images.getAllUploadedBy(List.of(11L, 11L), 1L))
                    .thenReturn(List.of(new ImageSummary(11L, "u11"), new ImageSummary(11L, "u11")));
            when(images.getAllUploadedBy(List.of(11L, 12L), 1L)).thenThrow(new ImageNotFoundException());
            ChatImageBridge bridge = new ChatImageBridge(images);

            assertThat(bridge.requireImageUrls(List.of(11L, 11L), 1L)).containsExactlyEntriesOf(Map.of(11L, "u11"));
            assertThatThrownBy(() -> bridge.requireImageUrls(List.of(11L, 12L), 1L)).isInstanceOf(ImageNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("ChatPushBridge 는")
    class Describe_push {

        @Test
        @DisplayName("it_메시지 ID·수신자·방 ID 로 채팅 푸시 아웃박스 적재 유스케이스를 호출한다")
        void it_enqueues_chat_push_outbox() {
            EnqueueChatPushUseCase enqueue = mock(EnqueueChatPushUseCase.class);

            new ChatPushBridge(enqueue).notifyNewMessage(100L, 2L, 10L);

            verify(enqueue).enqueue(new EnqueueChatPushCommand(100L, 2L, 10L));
            verifyNoMoreInteractions(enqueue);
        }
    }

    @Nested
    @DisplayName("ChatMemberBridge 는")
    class Describe_member {

        @Test
        @DisplayName("it_회원 공개 query 로 존재 여부를 판단한다")
        void it_checks_existence_via_member_query() {
            MemberAccountQuery members = mock(MemberAccountQuery.class);
            when(members.findById(1L)).thenReturn(Optional.of(mock(MemberAccount.class)));
            when(members.findById(2L)).thenReturn(Optional.empty());
            ChatMemberBridge bridge = new ChatMemberBridge(members);

            assertThat(bridge.exists(1L)).isTrue();
            assertThat(bridge.exists(2L)).isFalse();
        }
    }
}
