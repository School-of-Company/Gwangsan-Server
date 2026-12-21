package team.startup.gwangsan.application.image.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.image.data.DeleteImageCommand;
import team.startup.gwangsan.application.image.port.out.DeleteImagePort;
import team.startup.gwangsan.application.image.port.out.ImageStoragePort;
import team.startup.gwangsan.application.image.port.out.LoadImagePort;
import team.startup.gwangsan.domain.common.ActorContext;
import team.startup.gwangsan.domain.image.exception.ImageDeleteForbiddenException;
import team.startup.gwangsan.domain.image.exception.ImageNotFoundException;
import team.startup.gwangsan.domain.image.model.Image;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("DeleteImageService 단위 테스트")
class DeleteImageServiceTest {

    private static final String URL = "https://s3.example.com/image.png";
    private static final ActorContext UPLOADER = new ActorContext(7L, ActorContext.Role.ROLE_USER);
    private static final ActorContext OTHER_USER = new ActorContext(8L, ActorContext.Role.ROLE_USER);
    private static final ActorContext PLACE_ADMIN = new ActorContext(9L, ActorContext.Role.ROLE_PLACE_ADMIN);

    @InjectMocks private DeleteImageService service;

    @Mock private LoadImagePort loadImagePort;
    @Mock private ImageStoragePort imageStoragePort;
    @Mock private DeleteImagePort deleteImagePort;

    @Nested
    @DisplayName("execute() 메서드는")
    class Describe_execute {

        @Test
        @DisplayName("업로드한 회원이면 저장소 삭제 요청 후 DB 에서 이미지를 삭제한다")
        void it_deletes_storage_object_then_image() {
            when(loadImagePort.findById(1L)).thenReturn(Optional.of(new Image(1L, URL, null, 7L)));

            service.execute(new DeleteImageCommand(UPLOADER, 1L));

            InOrder order = inOrder(imageStoragePort, deleteImagePort);
            order.verify(imageStoragePort).delete(URL);
            order.verify(deleteImagePort).deleteById(1L);
        }

        @Test
        @DisplayName("업로드한 회원이 아니면 ImageDeleteForbiddenException 을 던지고 아무것도 지우지 않는다")
        void it_throws_image_delete_forbidden_exception_for_other_member() {
            when(loadImagePort.findById(1L)).thenReturn(Optional.of(new Image(1L, URL, null, 7L)));

            assertThatThrownBy(() -> service.execute(new DeleteImageCommand(OTHER_USER, 1L)))
                    .isInstanceOf(ImageDeleteForbiddenException.class);

            verifyNoInteractions(imageStoragePort, deleteImagePort);
        }

        @Test
        @DisplayName("업로드 회원 정보가 없는 기존 이미지는 일반 회원이 삭제할 수 없다")
        void it_throws_image_delete_forbidden_exception_for_legacy_image() {
            when(loadImagePort.findById(1L)).thenReturn(Optional.of(new Image(1L, URL, null, null)));

            assertThatThrownBy(() -> service.execute(new DeleteImageCommand(UPLOADER, 1L)))
                    .isInstanceOf(ImageDeleteForbiddenException.class);

            verifyNoInteractions(imageStoragePort, deleteImagePort);
        }

        @Test
        @DisplayName("관리자는 업로드 회원과 관계없이 삭제할 수 있다")
        void it_allows_admin_to_delete_any_image() {
            when(loadImagePort.findById(1L)).thenReturn(Optional.of(new Image(1L, URL, null, null)));

            service.execute(new DeleteImageCommand(PLACE_ADMIN, 1L));

            verify(imageStoragePort).delete(URL);
            verify(deleteImagePort).deleteById(1L);
        }

        @Test
        @DisplayName("이미지가 없으면 ImageNotFoundException 을 던지고 아무것도 지우지 않는다")
        void it_throws_image_not_found_exception() {
            when(loadImagePort.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.execute(new DeleteImageCommand(UPLOADER, 1L)))
                    .isInstanceOf(ImageNotFoundException.class);

            verifyNoInteractions(imageStoragePort, deleteImagePort);
        }
    }
}
