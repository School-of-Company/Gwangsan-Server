package team.startup.gwangsan.adapter.persistence.notification;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@DisplayName("채팅 푸시 아웃박스 V16 운영 스키마 마이그레이션")
class ChatPushOutboxMigrationTest {

    @Container
    static final MariaDBContainer<?> mariadb = new MariaDBContainer<>("mariadb:11.4");

    @Test
    @DisplayName("V16 마이그레이션이 적용되고 message_id 유니크 제약을 보장한다")
    void it_applies_v16_migration_and_enforces_unique_message_id() throws Exception {
        Flyway flyway = Flyway.configure()
                .dataSource(mariadb.getJdbcUrl(), mariadb.getUsername(), mariadb.getPassword())
                .baselineVersion("15")
                .target("16")
                .load();
        flyway.baseline();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        flyway.validate();

        try (var connection = DriverManager.getConnection(mariadb.getJdbcUrl(), mariadb.getUsername(), mariadb.getPassword());
             var sql = connection.createStatement()) {
            sql.execute("""
                    INSERT INTO tbl_chat_push_outbox
                        (message_id, recipient_id, room_id, status, attempt_count, next_retry_at, created_at, updated_at)
                    VALUES (1001, 2, 10, 'PENDING', 0, NOW(6), NOW(6), NOW(6))
                    """);

            assertThatThrownBy(() -> sql.execute("""
                    INSERT INTO tbl_chat_push_outbox
                        (message_id, recipient_id, room_id, status, attempt_count, next_retry_at, created_at, updated_at)
                    VALUES (1001, 2, 10, 'PENDING', 0, NOW(6), NOW(6), NOW(6))
                    """)).isInstanceOf(SQLException.class);
        }
    }
}
