-- 이미지를 업로드한 회원. 기존 이미지는 NULL 로 남아 관리자만 삭제할 수 있다.
-- 회원 탈퇴 처리와 무관하게 이미지 행이 남도록 FK 는 두지 않는다.
ALTER TABLE tbl_image
    ADD COLUMN uploader_id BIGINT NULL;
