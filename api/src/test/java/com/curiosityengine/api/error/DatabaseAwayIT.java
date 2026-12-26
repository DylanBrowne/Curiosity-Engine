package com.curiosityengine.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Its own database is a port where nothing listens. The program starts, and its first request finds out.
 *
 * <p>Left alone, the pool checks the database when the first request creates it, and fails at once. Without that check
 * the request waits for a connection, as in a running API whose database goes away, so the time limit is tested.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/curiosity",
        "spring.datasource.password=unused",
        "spring.datasource.hikari.initialization-fail-timeout=-1"
})
@AutoConfigureMockMvc
class DatabaseAwayIT {

    @Autowired
    private MockMvc mvc;

    @Test
    void databaseAwayIs503() throws Exception {
        long start = System.nanoTime();

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail")
                        .value("The data cannot be read at the moment. Please try again."));

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(6));
    }

    /** What is wrong with a range is known without the database. A good request shows that it is away. */
    @Test
    void badRangeIs400WithoutADatabase() throws Exception {
        mvc.perform(get("/api/v1/suggestions/random?lat=91&lon=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The parameter 'lat' must be between -90 and 90."));
        mvc.perform(get("/api/v1/suggestions/random?lat=0&lon=0"))
                .andExpect(status().isServiceUnavailable());
    }

    /** The documentation is made from the code, so it can be read while the database is away. */
    @Test
    void documentationNeedsNoDatabase() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths.length()").value(2));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
