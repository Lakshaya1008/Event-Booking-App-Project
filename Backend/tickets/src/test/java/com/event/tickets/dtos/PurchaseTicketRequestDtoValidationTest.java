package com.event.tickets.dtos;

import static org.assertj.core.api.Assertions.assertThat;

import com.event.tickets.domain.dtos.PurchaseTicketRequestDto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("PurchaseTicketRequestDto validation")
class PurchaseTicketRequestDtoValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void init() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    private Set<String> messagesFor(Integer quantity) {
        PurchaseTicketRequestDto dto = new PurchaseTicketRequestDto();
        dto.setQuantity(quantity);
        return validator.validate(dto).stream()
                .map(v -> v.getMessage()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("a missing quantity (null) is rejected")
    void nullRejected() {
        assertThat(messagesFor(null)).containsExactly("Quantity is required");
    }

    @ParameterizedTest(name = "quantity {0} is rejected")
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 11, 100, Integer.MAX_VALUE})
    @DisplayName("out-of-range quantities are rejected")
    void outOfRangeRejected(int quantity) {
        assertThat(messagesFor(quantity)).isNotEmpty();
    }

    @ParameterizedTest(name = "quantity {0} is accepted")
    @ValueSource(ints = {1, 2, 5, 10})
    @DisplayName("quantities 1 to 10 are accepted")
    void inRangeAccepted(int quantity) {
        assertThat(messagesFor(quantity)).isEmpty();
    }

    @Test
    @DisplayName("the default when the field is omitted from JSON is 1")
    void defaultIsOne() {
        assertThat(new PurchaseTicketRequestDto().getQuantity()).isEqualTo(1);
    }
}
