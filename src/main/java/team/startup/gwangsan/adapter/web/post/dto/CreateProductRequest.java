package team.startup.gwangsan.adapter.web.post.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import team.startup.gwangsan.domain.post.model.Mode;
import team.startup.gwangsan.domain.post.model.Product;
import team.startup.gwangsan.domain.post.model.Type;

import java.util.List;

public record CreateProductRequest(
        @NotNull Type type,
        @NotNull Mode mode,
        @NotNull @Size(max = 20) String title,
        @NotNull String content,
        @NotNull @PositiveOrZero @Max(Product.MAX_GWANGSAN) Integer gwangsan,
        List<Long> imageIds
) {
}
