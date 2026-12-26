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
 * start once the request has its connection, and waiting for one can take up to 3 more.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
public @interface ReadsOneGraph {
}
