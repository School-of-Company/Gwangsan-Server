package team.startup.gwangsan.adapter.persistence.image;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

@Entity(name = "Image")
@Getter
@NoArgsConstructor
@Table(name = "tbl_image")
@EntityListeners(AuditingEntityListener.class)
public class ImageJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "image_id")
    private Long id;

    @Column(name = "image_url", nullable = false)
    private String imageUrl;

    /** 업로드한 회원. 업로드 회원 기록 이전의 이미지는 null 이다. 회원 탈퇴와 무관하게 남도록 FK 는 두지 않는다. */
    @Column(name = "uploader_id")
    private Long uploaderId;

    @CreatedDate
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Builder
    public ImageJpaEntity(String imageUrl, Long uploaderId) {
        this.imageUrl = imageUrl;
        this.uploaderId = uploaderId;
    }
}
