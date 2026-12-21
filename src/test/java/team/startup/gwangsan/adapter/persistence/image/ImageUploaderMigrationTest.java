package team.startup.gwangsan.adapter.persistence.image;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.DriverManager;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@DisplayName("이미지 업로드 회원 V17 운영 스키마 마이그레이션")
class ImageUploaderMigrationTest {
    @Container static final MariaDBContainer<?> mariadb = new MariaDBContainer<>("mariadb:11.4");

    @Test
    void it_adds_nullable_uploader_column_preserving_existing_images() throws Exception {
        try (var connection = DriverManager.getConnection(mariadb.getJdbcUrl(), mariadb.getUsername(), mariadb.getPassword());
             var sql = connection.createStatement()) {
            sql.execute("""
                    CREATE TABLE tbl_image (image_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        image_url VARCHAR(255) NOT NULL, created_at DATETIME(6) NOT NULL)
                    """);
            sql.execute("INSERT INTO tbl_image (image_url, created_at) VALUES ('legacy.png', NOW(6))");
        }
        Flyway flyway = Flyway.configure().dataSource(mariadb.getJdbcUrl(), mariadb.getUsername(), mariadb.getPassword())
                .baselineOnMigrate(true).baselineVersion("16").target("17").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        flyway.validate();
        try (var connection = DriverManager.getConnection(mariadb.getJdbcUrl(), mariadb.getUsername(), mariadb.getPassword());
             var sql = connection.createStatement()) {
            sql.execute("INSERT INTO tbl_image (image_url, created_at, uploader_id) VALUES ('new.png', NOW(6), 7)");
            try (var rows = sql.executeQuery("SELECT image_url, uploader_id FROM tbl_image ORDER BY image_id")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("legacy.png");
                rows.getLong(2);
                assertThat(rows.wasNull()).isTrue();
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(2)).isEqualTo(7L);
            }
        }
    }
}
