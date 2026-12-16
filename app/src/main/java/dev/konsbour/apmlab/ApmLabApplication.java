package dev.konsbour.apmlab;

import java.time.Duration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@SpringBootApplication
public class ApmLabApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApmLabApplication.class, args);
    }

    /**
     * HTTP client for calls to the other services. It uses HttpURLConnection,
     * which the Elastic APM Java agent instruments: every call becomes an exit
     * span and carries the W3C traceparent header, so the downstream service
     * joins the same distributed trace.
     */
    @Bean
    RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return new RestTemplate(factory);
    }
}
