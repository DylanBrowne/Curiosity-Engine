package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ItemIdsTest {

    private static final String NOT_A_LIST = "The parameter 'exclude' must hold item IDs, separated by commas. "
            + "An item ID is a Q and a number, for example Q5317.";

    @Test
    void listHoldsTheIdsInOrder() {
        assertThat(ItemIds.list("exclude", "Q1,Q22")).containsExactly("Q1", "Q22");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void nothingIsAnEmptyList(String value) {
        assertThat(ItemIds.list("exclude", value)).isEmpty();
    }

    @Test
    void mostAllowedPass() {
        assertThat(ItemIds.list("exclude", ids(400))).hasSize(400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Q1,,Q2", "Q1,", "q1", "Q0", "Q1 ", "Q1,47.6123456"})
    void whatIsNoListIs400(String value) {
        assertRefused(() -> ItemIds.list("exclude", value), NOT_A_LIST);
    }

    @Test
    void tooManyIs400() {
        assertRefused(() -> ItemIds.list("exclude", ids(401)),
                "The parameter 'exclude' must hold at most 400 item IDs.");
    }

    @Test
    void optionalIsOneIdOrNone() {
        assertThat(ItemIds.optional("include", "Q5317")).isEqualTo("Q5317");
        assertThat(ItemIds.optional("include", null)).isNull();
        assertThat(ItemIds.optional("include", "")).isNull();
    }

    @Test
    void optionalThatIsNoIdIs400() {
        assertRefused(() -> ItemIds.optional("include", "x"),
                "The parameter 'include' must be an item ID: a Q and a number, for example Q5317.");
    }

    private static String ids(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(id -> "Q" + id).collect(Collectors.joining(","));
    }

    /** The whole reason, so that it cannot hold the value. */
    private static void assertRefused(ThrowingCallable call, String reason) {
        ResponseStatusException refused = catchThrowableOfType(ResponseStatusException.class, call);

        assertThat(refused).isNotNull();
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getReason()).isEqualTo(reason);
    }
}
