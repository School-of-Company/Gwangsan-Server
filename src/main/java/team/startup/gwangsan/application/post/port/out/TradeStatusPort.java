package team.startup.gwangsan.application.post.port.out;

public interface TradeStatusPort {
    /** 현재 거래 상태를 채팅방 참여자에게 커밋 후 전달한다. 상품 상태를 저장한 뒤 호출한다. */
    void publishChanged(Long roomId, Long productId, Long buyerId, Long sellerId);

    /** 게시글 내용이 바뀌었으므로 대기 중인 거래 완료 요청을 무효로 하고 채팅방에 상태를 다시 알린다. */
    void invalidatePendingCompletions(Long productId);
}
