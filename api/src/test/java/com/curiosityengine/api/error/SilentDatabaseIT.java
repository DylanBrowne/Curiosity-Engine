package com.curiosityengine.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.curiosityengine.api.support.ApiTestBase;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

/**
 * A database that goes silent: its connections stay open and nothing comes back over them. A limit that the server
 * keeps, or that needs an answer from it, does not end such a wait.
 */
class SilentDatabaseIT extends ApiTestBase {

    /** As many requests as the pool of the tests has connections. */
    private static final int IN_FLIGHT = 4;

    /**
     * A query that is under way when the database goes silent ends about 7 seconds later: 5 for the read, 2 more for
     * the driver's request to cancel it. The rest is room for a slow computer.
     */
    private static final Duration LIMIT = Duration.ofSeconds(11);

    private static final String PAGE = "/api/v1/items/Q1";

    @Test
    void silentDatabaseIs503AndComesBack() throws Exception {
        graph.clear();
        graph.place("Q1", "A hill", 47.7, -122.3);
        assertThat(statusOfThePage()).isEqualTo(200);

        // Not closed by try-with-resources: that would wait without end for a request that hangs.
        ExecutorService readers = Executors.newCachedThreadPool();
        try {
            List<Future<Integer>> answers = new ArrayList<>();
            graph.whileItemsAreLocked(() -> {
                // These hold every connection and are in a query when the database goes silent.
                ask(readers, answers, IN_FLIGHT);
                waitUntilTheyAllWait();
                whileDatabaseIsSilent(() -> {
                    // These come afterwards.
                    ask(readers, answers, IN_FLIGHT);
                    long end = System.nanoTime() + LIMIT.toNanos();
                    for (Future<Integer> answer : answers) {
                        assertThat(statusBy(answer, end)).isEqualTo(503);
                    }
                });
            });
        } finally {
            readers.shutdownNow();
        }

        // The pool replaces what it lost by itself. The first tries may still meet the old connections.
        long end = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        int status = statusOfThePage();
        while (status != 200 && System.nanoTime() < end) {
            Thread.sleep(200);
            status = statusOfThePage();
        }
        assertThat(status).isEqualTo(200);
    }

    private void ask(ExecutorService readers, List<Future<Integer>> answers, int requests) {
        for (int i = 0; i < requests; i++) {
            answers.add(readers.submit(this::statusOfThePage));
        }
    }

    private int statusOfThePage() throws Exception {
        return mvc.perform(get(PAGE)).andReturn().getResponse().getStatus();
    }

    /** Well inside the 2 seconds that the server gives a query. */
    private static void waitUntilTheyAllWait() {
        long end = System.nanoTime() + Duration.ofMillis(1500).toNanos();
        while (graph.queriesWaitingForALock() < IN_FLIGHT) {
            assertThat(System.nanoTime()).as("every request waits for the lock").isLessThan(end);
            sleep(20);
        }
    }

    private static int statusBy(Future<Integer> answer, long end) {
        try {
            return answer.get(Math.max(0, end - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError("A request had no answer after " + LIMIT.toSeconds() + " s", e);
        } catch (InterruptedException | ExecutionException e) {
            throw new AssertionError(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
