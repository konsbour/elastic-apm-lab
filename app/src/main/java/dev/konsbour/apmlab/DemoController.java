package dev.konsbour.apmlab;

import co.elastic.apm.api.ElasticApm;
import co.elastic.apm.api.Span;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints that produce different shapes of APM data:
 * fast requests, slow requests, errors and a request with a custom span.
 */
@RestController
@RequestMapping("/api")
public class DemoController {

    @GetMapping("/hello")
    public Map<String, String> hello() {
        return Map.of("message", "hello from apm-lab");
    }

    /** Sleeps 100-1500 ms so latency charts and percentiles have spread. */
    @GetMapping("/slow")
    public Map<String, Object> slow() throws InterruptedException {
        long sleptMs = ThreadLocalRandom.current().nextLong(100, 1500);
        Thread.sleep(sleptMs);
        return Map.of("sleptMs", sleptMs);
    }

    /** Fails about 30% of the time so the Errors tab and error rate have data. */
    @GetMapping("/fail")
    public Map<String, String> fail() {
        if (ThreadLocalRandom.current().nextInt(10) < 3) {
            throw new IllegalStateException("Simulated failure for APM error tracking");
        }
        return Map.of("status", "ok");
    }

    /** Wraps a simulated database call in a custom span, visible in the trace waterfall. */
    @GetMapping("/orders/{id}")
    public Map<String, Object> order(@PathVariable String id) throws InterruptedException {
        Span span = ElasticApm.currentSpan().startSpan("db", "simulated", "query");
        try {
            span.setName("SELECT order by id");
            Thread.sleep(ThreadLocalRandom.current().nextLong(20, 100));
        } catch (InterruptedException e) {
            span.captureException(e);
            Thread.currentThread().interrupt();
            throw e;
        } finally {
            span.end();
        }
        return Map.of("orderId", id, "status", "SHIPPED");
    }
}
