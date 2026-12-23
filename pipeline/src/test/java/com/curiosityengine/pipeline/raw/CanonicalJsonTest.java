package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class CanonicalJsonTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();

    @Test
    void fieldsAreSortedAtEveryLevel() {
        String json = """
                {"b": {"d": 1, "c": null}, "a": [{"f": "x", "e": true}]}""";

        assertThat(CanonicalJson.of(mapper, json))
                .isEqualTo("{\"a\":[{\"e\":true,\"f\":\"x\"}],\"b\":{\"c\":null,\"d\":1}}");
    }

    @Test
    void arrayOrderIsKept() {
        assertThat(CanonicalJson.of(mapper, "[2, 1, [\"b\", \"a\"]]")).isEqualTo("[2,1,[\"b\",\"a\"]]");
    }
}
