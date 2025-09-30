package ca.taylorstacey.demos;

import com.google.gson.JsonObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class AutoscalerController {

    private final WorkerPoolManager workerPoolManager;
    private final MetricReader metricReader;

    @Value("${pubsub.subscription-id}")
    private String subscriptionId;

    public AutoscalerController(WorkerPoolManager workerPoolManager, MetricReader metricReader) {
        this.workerPoolManager = workerPoolManager;
        this.metricReader = metricReader;
    }

    @PostMapping("/scale/{workerPoolName}")
    public ResponseEntity<Map<String, Object>> scaleUp(@PathVariable String workerPoolName) {
        try {
            JsonObject workerPool = workerPoolManager.getWorkerPool(workerPoolName);
            if (workerPool == null) {
                return ResponseEntity.notFound().build();
            }

            int currentInstances = workerPool.getAsJsonObject("scaling").get("manualInstanceCount").getAsInt();
            int newInstanceCount = currentInstances + 1;

            JsonObject operation = workerPoolManager.updateWorkerPool(workerPoolName, newInstanceCount);
            workerPoolManager.waitForOperation(operation.get("name").getAsString());

            Map<String, Object> response = new HashMap<>();
            response.put("workerPoolName", workerPoolName);
            response.put("previousInstances", currentInstances);
            response.put("newInstances", newInstanceCount);
            response.put("status", "success");

            return ResponseEntity.ok(response);
        } catch (IOException | InterruptedException e) {
            Map<String, Object> error = new HashMap<>();
            error.put("status", "error");
            error.put("message", e.getMessage());
            return ResponseEntity.internalServerError().body(error);
        }
    }

    @GetMapping("/status/{workerPoolName}")
    public ResponseEntity<Map<String, Object>> getStatus(@PathVariable String workerPoolName) {
        try {
            JsonObject workerPool = workerPoolManager.getWorkerPool(workerPoolName);
            if (workerPool == null) {
                return ResponseEntity.notFound().build();
            }

            int currentInstances = workerPool.getAsJsonObject("scaling").get("manualInstanceCount").getAsInt();

            Map<String, Object> response = new HashMap<>();
            response.put("workerPoolName", workerPoolName);
            response.put("currentInstances", currentInstances);
            response.put("status", "success");

            return ResponseEntity.ok(response);
        } catch (IOException e) {
            Map<String, Object> error = new HashMap<>();
            error.put("status", "error");
            error.put("message", e.getMessage());
            return ResponseEntity.internalServerError().body(error);
        }
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> getMetrics() {
        MetricReader.PubSubMetrics metrics = metricReader.getMetrics(subscriptionId);

        Map<String, Object> response = new HashMap<>();
        response.put("subscriptionId", subscriptionId);
        response.put("unackedMessages", metrics.getUnackedMessages());
        response.put("oldestMessageAgeSeconds", metrics.getOldestMessageAgeSeconds());

        return ResponseEntity.ok(response);
    }

    @GetMapping("/metrics/{subscriptionId}")
    public ResponseEntity<Map<String, Object>> getMetricsForSubscription(@PathVariable String subscriptionId) {
        MetricReader.PubSubMetrics metrics = metricReader.getMetrics(subscriptionId);

        Map<String, Object> response = new HashMap<>();
        response.put("subscriptionId", subscriptionId);
        response.put("unackedMessages", metrics.getUnackedMessages());
        response.put("oldestMessageAgeSeconds", metrics.getOldestMessageAgeSeconds());

        return ResponseEntity.ok(response);
    }
}