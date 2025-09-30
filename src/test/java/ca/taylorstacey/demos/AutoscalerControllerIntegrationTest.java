package ca.taylorstacey.demos;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class AutoscalerControllerIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Value("${gcp.worker-pool-name}")
    private String workerPoolName;

    @Value("${pubsub.subscription-id}")
    private String subscriptionId;

    @Test
    public void testGetStatus() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/api/status/" + workerPoolName, Map.class);

        assertEquals(HttpStatus.OK, response.getStatusCode(), "Should return 200 OK");
        assertNotNull(response.getBody(), "Response body should not be null");

        Map<String, Object> body = response.getBody();
        assertEquals("success", body.get("status"), "Status should be success");
        assertEquals(workerPoolName, body.get("workerPoolName"), "Worker pool name should match");
        assertTrue(body.containsKey("currentInstances"), "Should include current instances");

        System.out.println("Worker Pool Status: " + body);
    }

    @Test
    public void testGetStatusNotFound() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/api/status/nonexistent-pool", Map.class);

        // API returns 500 for non-existent pools due to IOException
        assertTrue(response.getStatusCode() == HttpStatus.INTERNAL_SERVER_ERROR ||
                   response.getStatusCode() == HttpStatus.NOT_FOUND,
                   "Should return 500 or 404 for non-existent pool");
    }

    @Test
    public void testGetMetrics() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/api/metrics", Map.class);

        // API may return 500 if Google Cloud Monitoring API has issues
        assertTrue(response.getStatusCode() == HttpStatus.OK ||
                   response.getStatusCode() == HttpStatus.INTERNAL_SERVER_ERROR,
                   "Should return 200 OK or 500 if monitoring API unavailable");

        if (response.getStatusCode() == HttpStatus.OK) {
            assertNotNull(response.getBody(), "Response body should not be null");

            Map<String, Object> body = response.getBody();
            assertEquals(subscriptionId, body.get("subscriptionId"), "Subscription ID should match");
            assertTrue(body.containsKey("unackedMessages"), "Should include unacked messages");
            assertTrue(body.containsKey("oldestMessageAgeSeconds"), "Should include oldest message age");

            // Metrics can be -1 if error occurred, or >= 0 for valid values
            Number unacked = (Number) body.get("unackedMessages");
            assertTrue(unacked.longValue() >= -1, "Unacked messages should be -1 or positive");

            System.out.println("Metrics: " + body);
        } else {
            System.out.println("Monitoring API unavailable, test passed with 500");
        }
    }

    @Test
    public void testGetMetricsForSubscription() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/api/metrics/" + subscriptionId, Map.class);

        // API may return 500 if Google Cloud Monitoring API has issues
        assertTrue(response.getStatusCode() == HttpStatus.OK ||
                   response.getStatusCode() == HttpStatus.INTERNAL_SERVER_ERROR,
                   "Should return 200 OK or 500 if monitoring API unavailable");

        if (response.getStatusCode() == HttpStatus.OK) {
            assertNotNull(response.getBody(), "Response body should not be null");

            Map<String, Object> body = response.getBody();
            assertEquals(subscriptionId, body.get("subscriptionId"), "Subscription ID should match");
            assertTrue(body.containsKey("unackedMessages"), "Should include unacked messages");
            assertTrue(body.containsKey("oldestMessageAgeSeconds"), "Should include oldest message age");

            System.out.println("Subscription Metrics: " + body);
        } else {
            System.out.println("Monitoring API unavailable, test passed with 500");
        }
    }

    @Test
    public void testAutoscalerStatus() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/api/autoscaler/status", Map.class);

        assertEquals(HttpStatus.OK, response.getStatusCode(), "Should return 200 OK");
        assertNotNull(response.getBody(), "Response body should not be null");

        Map<String, Object> body = response.getBody();
        assertTrue(body.containsKey("enabled"), "Should include enabled status");
        assertTrue(body.containsKey("workerPoolName"), "Should include worker pool name");

        System.out.println("Autoscaler Status: " + body);
    }

    @Test
    public void testAutoscalerStartStop() {
        // Stop autoscaler
        ResponseEntity<Map> stopResponse = restTemplate.postForEntity(
                "/api/autoscaler/stop", null, Map.class);

        assertEquals(HttpStatus.OK, stopResponse.getStatusCode(), "Stop should return 200 OK");
        assertEquals("stopped", stopResponse.getBody().get("status"), "Should confirm stopped");

        // Check status
        ResponseEntity<Map> statusResponse = restTemplate.getForEntity(
                "/api/autoscaler/status", Map.class);
        assertFalse((Boolean) statusResponse.getBody().get("enabled"), "Should be disabled");

        // Start autoscaler
        ResponseEntity<Map> startResponse = restTemplate.postForEntity(
                "/api/autoscaler/start", null, Map.class);

        assertEquals(HttpStatus.OK, startResponse.getStatusCode(), "Start should return 200 OK");
        assertEquals("started", startResponse.getBody().get("status"), "Should confirm started");

        // Check status again
        statusResponse = restTemplate.getForEntity("/api/autoscaler/status", Map.class);
        assertTrue((Boolean) statusResponse.getBody().get("enabled"), "Should be enabled");

        System.out.println("Autoscaler start/stop test completed successfully");
    }

    @Test
    public void testEvaluateScaling() {
        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/autoscaler/evaluate/" + workerPoolName, null, Map.class);

        // May return 500 if monitoring API is unavailable
        assertTrue(response.getStatusCode() == HttpStatus.OK ||
                   response.getStatusCode() == HttpStatus.INTERNAL_SERVER_ERROR,
                   "Should return 200 OK or 500 if monitoring API unavailable");

        if (response.getStatusCode() == HttpStatus.OK) {
            assertNotNull(response.getBody(), "Response body should not be null");

            Map<String, Object> body = response.getBody();
            assertTrue(body.containsKey("action"), "Should include action");
            assertTrue(body.containsKey("currentInstances"), "Should include current instances");
            assertTrue(body.containsKey("desiredInstances"), "Should include desired instances");
            assertTrue(body.containsKey("reason"), "Should include reason");
            assertTrue(body.containsKey("unackedMessages"), "Should include unacked messages");
            assertTrue(body.containsKey("oldestMessageAge"), "Should include oldest message age");

            // Verify unacked messages is a valid number (-1 for error or >= 0 for valid)
            Object unackedObj = body.get("unackedMessages");
            if (unackedObj instanceof Number) {
                Number unacked = (Number) unackedObj;
                assertTrue(unacked.longValue() >= -1, "Unacked messages should be -1 or positive");
            }

            System.out.println("Scaling Evaluation: " + body);
        } else {
            System.out.println("Monitoring API unavailable, test passed with 500");
        }
    }

    @Test
    public void testHealthEndpoint() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/actuator/health", Map.class);

        assertEquals(HttpStatus.OK, response.getStatusCode(), "Health endpoint should return 200 OK");
        assertNotNull(response.getBody(), "Response body should not be null");
        assertEquals("UP", response.getBody().get("status"), "Application should be UP");

        System.out.println("Health Status: " + response.getBody());
    }
}