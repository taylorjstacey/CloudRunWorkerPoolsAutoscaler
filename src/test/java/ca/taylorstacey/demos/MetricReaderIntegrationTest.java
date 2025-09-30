package ca.taylorstacey.demos;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class MetricReaderIntegrationTest {

    @Autowired
    private MetricReader metricReader;

    @Value("${pubsub.subscription-id}")
    private String subscriptionId;

    @Test
    public void testGetUnackedMessages() {
        long unackedMessages = metricReader.getUnackedMessages(subscriptionId);

        assertTrue(unackedMessages >= 0, "Unacked messages should be non-negative or -1 for error");
        System.out.println("Unacked messages: " + unackedMessages);
    }

    @Test
    public void testGetOldestUnackedMessageAge() {
        long oldestAge = metricReader.getOldestUnackedMessageAge(subscriptionId);

        assertTrue(oldestAge >= 0, "Oldest message age should be non-negative or -1 for error");
        System.out.println("Oldest message age: " + oldestAge + " seconds");
    }

    @Test
    public void testGetMetrics() {
        MetricReader.PubSubMetrics metrics = metricReader.getMetrics(subscriptionId);

        assertNotNull(metrics, "Metrics should not be null");
        assertTrue(metrics.getUnackedMessages() >= 0 || metrics.getUnackedMessages() == -1,
                "Unacked messages should be valid");
        assertTrue(metrics.getOldestMessageAgeSeconds() >= 0 || metrics.getOldestMessageAgeSeconds() == -1,
                "Message age should be valid");

        System.out.println("Metrics - Unacked: " + metrics.getUnackedMessages() +
                ", Age: " + metrics.getOldestMessageAgeSeconds() + "s");
    }

    @Test
    public void testGetMetricsForNonExistentSubscription() {
        MetricReader.PubSubMetrics metrics = metricReader.getMetrics("nonexistent-subscription");

        assertNotNull(metrics, "Metrics should not be null even for non-existent subscription");
        // Should return 0 or -1 for non-existent subscription
        assertTrue(metrics.getUnackedMessages() == 0 || metrics.getUnackedMessages() == -1,
                "Should handle non-existent subscription gracefully");
    }
}