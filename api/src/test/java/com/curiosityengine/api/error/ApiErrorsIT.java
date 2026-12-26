package com.curiosityengine.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.time.Duration;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;

/** Makes the queries of a page slow or broken, through a spy on the client that every query starts with. */
@ExtendWith(OutputCaptureExtension.class)
class ApiErrorsIT extends ApiTestBase {

    private static final String UNAVAILABLE = """
            {
              "title": "Service Unavailable",
              "status": 503,
              "detail": "The data cannot be read at the moment. Please try again."
            }
            """;

    private static final String BROKEN = """
            {
              "title": "Internal Server Error",
              "status": 500,
              "detail": "Something went wrong here."
            }
            """;

    @MockitoSpyBean
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    /** Not the spy, and on the same connection as the request. */
    private JdbcClient unwatched;

    @BeforeEach
    void writeOnePlace() {
        unwatched = JdbcClient.create(dataSource);
        graph.clear();
        graph.place("Q1", "A hill", 47.6, -122.3);
    }

    @Test
    void unknownAddressIs404() throws Exception {
        mvc.perform(get("/api/v1/nothing"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(content().json("""
                        {"title": "Not Found", "status": 404, "detail": "There is nothing at this address."}
                        """, JsonCompareMode.STRICT));
    }

    /** Every query stays under the limit of 2 seconds, and together they pass the 5 of the request. */
    @Test
    void slowRequestIs503(CapturedOutput output) throws Exception {
        doAnswer(invocation -> {
            unwatched.sql("select pg_sleep(1.4)").query().singleRow();
            return invocation.callRealMethod();
        }).when(jdbc).sql(anyString());
        long start = System.nanoTime();

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json(UNAVAILABLE, JsonCompareMode.STRICT));

        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isBetween(Duration.ofMillis(4500), Duration.ofMillis(6500));
        assertThat(output).contains("The data could not be read");
    }

    @Test
    void errorShowsNoSql(CapturedOutput output) throws Exception {
        doAnswer(invocation -> unwatched.sql("select secret from curated.nowhere"))
                .when(jdbc).sql(anyString());

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(content().json(UNAVAILABLE, JsonCompareMode.STRICT));

        // The cause is in the log, the address is not.
        assertThat(output).contains("curated.nowhere").doesNotContain("/api/v1/items");
    }

    @Test
    void unexpectedFailureShowsNoDetails(CapturedOutput output) throws Exception {
        doThrow(new IllegalStateException("select secret from curated.item")).when(jdbc).sql(anyString());

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(content().json(BROKEN, JsonCompareMode.STRICT));

        assertThat(output).contains("select secret from curated.item").doesNotContain("/api/v1/items");
    }

    /** A failure that Spring's own handler answers, not one of ours. */
    @Test
    void springsOwnServerFailureIsLogged(CapturedOutput output) throws Exception {
        doThrow(new HttpMessageNotWritableException("cannot write this")).when(jdbc).sql(anyString());

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Failed to write request"));

        assertThat(output).contains("cannot write this").doesNotContain("/api/v1/items");
    }
}
