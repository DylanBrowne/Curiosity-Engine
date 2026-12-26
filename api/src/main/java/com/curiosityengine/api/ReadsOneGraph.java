package com.curiosityengine.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Marks the one transaction of a request. A build may replace the graph at any moment, so all queries of a request
 * read the same snapshot, taken by the first of them. One query may take 2 seconds, the whole transaction 5. Those 5
 * start once the request has its connection, and waiting for one can take up to 3 more: about 8 with a slow database.
 *
 * <p>A database that has gone silent cannot be told to stop, so only the driver's limit of 5 seconds for each answer
 * ends the wait (see {@code application.yml}). A query that starts just before the transaction's 5 are over can so end
 * 10 after the transaction began. With the time to get a connection, which is up to 5 where the pool first checks an
 * idle one, a request has its answer after 15 seconds at the very worst.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
public @interface ReadsOneGraph {
}
