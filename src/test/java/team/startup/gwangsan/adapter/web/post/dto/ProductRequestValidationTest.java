package team.startup.gwangsan.adapter.web.post.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import team.startup.gwangsan.domain.post.model.Mode;
import team.startup.gwangsan.domain.post.model.Product;
import team.startup.gwangsan.domain.post.model.Type;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("게시글 요청 DTO 광산 검증")
class ProductRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static Set<String> violatedFields(Object request) {
        Set<? extends ConstraintViolation<?>> violations = validator.validate(request);
        return violations.stream().map(v -> v.getPropertyPath().toString())
                .collect(java.util.stream.Collectors.toSet());
    }

    private static CreateProductRequest create(int gwangsan) {
        return new CreateProductRequest(Type.SERVICE, Mode.GIVER, "제목", "내용", gwangsan, List.of());
    }

    private static PatchProductRequest patch(int gwangsan) {
        return new PatchProductRequest(Type.SERVICE, Mode.GIVER, "제목", "내용", gwangsan, List.of());
    }

    @Nested
    @DisplayName("생성 요청은")
    class Describe_create {

        @ParameterizedTest
        @ValueSource(ints = {-1, -5000, Product.MAX_GWANGSAN + 1})
        @DisplayName("음수이거나 상한을 넘는 광산을 거절한다")
        void it_rejects_out_of_range_gwangsan(int gwangsan) {
            assertThat(violatedFields(create(gwangsan))).containsExactly("gwangsan");
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 5000, Product.MAX_GWANGSAN})
        @DisplayName("0 이상 상한 이하의 광산은 통과한다")
        void it_accepts_in_range_gwangsan(int gwangsan) {
            assertThat(violatedFields(create(gwangsan))).isEmpty();
        }
    }

    @Nested
    @DisplayName("수정 요청은")
    class Describe_patch {

        @ParameterizedTest
        @ValueSource(ints = {-1, -5000, Product.MAX_GWANGSAN + 1})
        @DisplayName("음수이거나 상한을 넘는 광산을 거절한다")
        void it_rejects_out_of_range_gwangsan(int gwangsan) {
            assertThat(violatedFields(patch(gwangsan))).containsExactly("gwangsan");
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 5000, Product.MAX_GWANGSAN})
        @DisplayName("0 이상 상한 이하의 광산은 통과한다")
        void it_accepts_in_range_gwangsan(int gwangsan) {
            assertThat(violatedFields(patch(gwangsan))).isEmpty();
        }
    }
}
