package team.startup.gwangsan.adapter.persistence.member;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.domain.member.exception.NotFoundMemberDetailException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@DisplayName("GwangsanBalancePersistenceAdapter 단위 테스트")
class GwangsanBalancePersistenceAdapterTest {

    private final MemberDetailJpaRepository memberDetailJpaRepository = mock(MemberDetailJpaRepository.class);
    private final GwangsanLedgerJpaRepository gwangsanLedgerJpaRepository = mock(GwangsanLedgerJpaRepository.class);
    private final GwangsanBalancePersistenceAdapter adapter =
            new GwangsanBalancePersistenceAdapter(memberDetailJpaRepository, gwangsanLedgerJpaRepository);

    @Nested
    @DisplayName("add() 는")
    class Describe_add {

        @Test
        @DisplayName("잔액 갱신 후 잠금 읽기(findGwangsanForUpdate)로 최신 잔액을 반환한다")
        void it_updates_and_reads_balance_with_lock() {
            when(memberDetailJpaRepository.addGwangsan(1L, 0)).thenReturn(1);
            when(memberDetailJpaRepository.findGwangsanForUpdate(1L)).thenReturn(Optional.of(1_500));

            int balanceAfter = adapter.add(1L, 0);

            assertThat(balanceAfter).isEqualTo(1_500);
            var order = inOrder(memberDetailJpaRepository);
            order.verify(memberDetailJpaRepository).addGwangsan(1L, 0);
            order.verify(memberDetailJpaRepository).findGwangsanForUpdate(1L);
        }

        @Test
        @DisplayName("갱신된 회원 상세가 없으면 NotFoundMemberDetailException 을 던진다")
        void it_throws_when_update_affects_no_rows() {
            when(memberDetailJpaRepository.addGwangsan(1L, 100)).thenReturn(0);

            assertThatThrownBy(() -> adapter.add(1L, 100))
                    .isInstanceOf(NotFoundMemberDetailException.class);
            verify(memberDetailJpaRepository, never()).findGwangsanForUpdate(anyLong());
        }

        @Test
        @DisplayName("잠금 읽기 결과가 비어 있으면 NotFoundMemberDetailException 을 던진다")
        void it_throws_when_locked_read_is_empty() {
            when(memberDetailJpaRepository.addGwangsan(1L, 100)).thenReturn(1);
            when(memberDetailJpaRepository.findGwangsanForUpdate(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> adapter.add(1L, 100))
                    .isInstanceOf(NotFoundMemberDetailException.class);
        }
    }
}
