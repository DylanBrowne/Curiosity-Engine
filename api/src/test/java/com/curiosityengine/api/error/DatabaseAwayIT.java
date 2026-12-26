package com.curiosityengine.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Its own database is a port where nothing listens. The program starts, and its first request finds out. All other
 * settings are the shipped ones, so the pool here is the pool of an API that was started before its database.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/curiosity",
        "spring.datasource.password=unused"
})
@AutoConfigureMockMvc
class DatabaseAwayIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DataSource database;

    /** ADR 0008 counts with this number: so many connections for each running API. */
    @Test
    void poolHasTheSizeOfTheConnectionBudget() throws Exception {
        assertThat(database.unwrap(HikariDataSource.class).getHikariConfigMXBean().getMaximumPoolSize()).isEqualTo(10);
    }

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

    /** No request waits for the ones before it. */
    @Test
    void requestsAtOnceDoNotQueue() throws Exception {
        Callable<Duration> request = () -> {
            long start = System.nanoTime();
            mvc.perform(get("/api/v1/items/Q1")).andExpect(status().isServiceUnavailable());
            return Duration.ofNanos(System.nanoTime() - start);
        };

        try (var readers = Executors.newFixedThreadPool(12)) {
            for (Future<Duration> time : readers.invokeAll(Collections.nCopies(12, request))) {
                assertThat(time.get()).isLessThan(Duration.ofSeconds(6));
            }
        }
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
