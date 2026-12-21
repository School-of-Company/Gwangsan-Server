package team.startup.gwangsan.domain.image.model;

import java.time.LocalDateTime;

/** uploaderId 는 업로드한 회원. 업로드 회원 기록 이전에 만들어진 이미지는 null 이다. */
public record Image(Long id, String imageUrl, LocalDateTime createdAt, Long uploaderId) {

    public Image(Long id, String imageUrl, LocalDateTime createdAt) {
        this(id, imageUrl, createdAt, null);
    }

    public static Image create(String imageUrl, Long uploaderId) {
        return new Image(null, imageUrl, null, uploaderId);
    }

    public boolean isCreatedBefore(LocalDateTime cutoff) {
        return createdAt != null && createdAt.isBefore(cutoff);
    }

    public boolean isUploadedBy(Long memberId) {
        return uploaderId != null && uploaderId.equals(memberId);
    }

    /** 업로드한 회원 또는 관리자만 삭제할 수 있다. 업로드 회원 정보가 없는 기존 이미지는 관리자만 삭제한다. */
    public boolean isDeletableBy(Long memberId, boolean admin) {
        return admin || isUploadedBy(memberId);
    }
}
