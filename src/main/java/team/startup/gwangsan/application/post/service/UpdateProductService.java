package team.startup.gwangsan.application.post.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.post.data.UpdateProductCommand;
import team.startup.gwangsan.application.post.port.in.UpdateProductUseCase;
import team.startup.gwangsan.application.post.port.out.ProductImageAssetPort;
import team.startup.gwangsan.application.post.port.out.ProductImagePort;
import team.startup.gwangsan.application.post.port.out.ProductPort;
import team.startup.gwangsan.application.post.port.out.TradeStatusPort;
import team.startup.gwangsan.domain.post.exception.NotFoundProductException;
import team.startup.gwangsan.domain.post.model.Product;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UpdateProductService implements UpdateProductUseCase {

    private final ProductPort productPort;
    private final ProductImagePort productImagePort;
    private final ProductImageAssetPort imageAssetPort;
    private final TradeStatusPort tradeStatusPort;

    @Override
    @Transactional
    public void execute(UpdateProductCommand command) {
        // 거래 완료·예약과 같은 상품 잠금으로 직렬화해 상태 검사 후 완료된 게시글을 덮어쓰지 않게 한다.
        Product product = productPort.lockActive(command.productId())
                .orElseThrow(NotFoundProductException::new);
        List<Long> imageIds = command.imageIds() != null ? command.imageIds() : List.of();
        product.update(command.actorId(), command.type(), command.mode(), command.title(),
                command.description(), command.gwangsan(), imageIds);
        // 상대가 동의(완료 요청)한 내용이 바뀌므로 대기 요청을 무효로 하고 다시 동의를 받게 한다.
        // ponytail: 실제로 바뀐 필드가 없어도 저장하면 무효로 한다. 앱이 변경 없이 저장을 자주 보내면 비교를 추가한다.
        tradeStatusPort.invalidatePendingCompletions(product.getId());
        imageAssetPort.requireExisting(imageIds);

        productPort.save(product);
        Set<Long> removedImageIds = productImagePort.replaceImages(product.getId(), imageIds);
        imageAssetPort.requestUnusedCleanup(product.getId(), removedImageIds);
    }
}
