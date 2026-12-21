package team.startup.gwangsan.adapter.persistence.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ChatPushOutboxJpaRepository extends JpaRepository<ChatPushOutboxJpaEntity, Long> {
    Optional<ChatPushOutboxJpaEntity> findByMessageId(Long messageId);
}
