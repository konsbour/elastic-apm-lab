package dev.konsbour.apmlab;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

/**
 * Checkout flow across three services, which shows up in Kibana as one
 * distributed trace:
 *   order-service -> inventory-service (stock lookup, PostgreSQL)
 *                 -> payment-service   (payment)
 *                 -> inventory-service (reserve one item)
 */
@RestController
@RequestMapping("/api")
public class CheckoutController {

    private final RestTemplate rest;
    private final String inventoryUrl;
    private final String paymentUrl;

    public CheckoutController(
            RestTemplate rest,
            @Value("${inventory.url}") String inventoryUrl,
            @Value("${payment.url}") String paymentUrl) {
        this.rest = rest;
        this.inventoryUrl = inventoryUrl;
        this.paymentUrl = paymentUrl;
    }

    @GetMapping("/checkout/{sku}")
    public ResponseEntity<Map<String, Object>> checkout(@PathVariable String sku) {
        Map<?, ?> stock = rest.getForObject(inventoryUrl + "/stock/{sku}", Map.class, sku);
        int available = stock == null ? 0 : ((Number) stock.get("available")).intValue();
        if (available <= 0) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("sku", sku, "status", "OUT_OF_STOCK"));
        }

        // A 5xx from payment-service throws here; the agent records the error
        // on this transaction and the request returns 500.
        Map<?, ?> payment = rest.postForObject(
                paymentUrl + "/payments", Map.of("sku", sku, "amount", 19.99), Map.class);

        rest.postForObject(inventoryUrl + "/stock/{sku}/reserve", null, Map.class, sku);

        Object paymentId = payment == null ? "unknown" : payment.get("paymentId");
        return ResponseEntity.ok(Map.of("sku", sku, "status", "CONFIRMED", "paymentId", paymentId));
    }
}
