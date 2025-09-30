package ca.taylorstacey.demos;

import com.google.api.gax.rpc.ApiException;
import com.google.cloud.monitoring.v3.MetricServiceClient;
import com.google.monitoring.v3.ListTimeSeriesRequest;
import com.google.monitoring.v3.ProjectName;
import com.google.monitoring.v3.TimeInterval;
import com.google.monitoring.v3.TimeSeries;
import com.google.protobuf.util.Timestamps;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

@Service
public class MetricReader {

    private static final Logger logger = Logger.getLogger(MetricReader.class.getName());

    private final String projectId;

    public MetricReader(@Value("${gcp.project-id}") String projectId) {
        this.projectId = projectId;
    }

    /**
     * Reads the number of unacked messages for a Pub/Sub subscription (regional metric).
     *
     * @param subscriptionId Your Pub/Sub subscription ID.
     * @return The number of unacked messages, or -1 if an error occurs.
     */
    public long getUnackedMessages(String subscriptionId) {
        try (MetricServiceClient metricServiceClient = MetricServiceClient.create()) {
            long nowMillis = System.currentTimeMillis();
            TimeInterval interval = TimeInterval.newBuilder()
                    .setEndTime(Timestamps.fromMillis(nowMillis))
                    .setStartTime(Timestamps.fromMillis(nowMillis - (60 * 5 * 1000))) // 5 minutes ago
                    .build();

            String filter = String.format(
                    "metric.type=\"pubsub.googleapis.com/subscription/num_unacked_messages_by_region\" AND resource.labels.subscription_id=\"%s\"",
                    subscriptionId
            );

            ListTimeSeriesRequest request = ListTimeSeriesRequest.newBuilder()
                    .setName(ProjectName.of(projectId).toString())
                    .setFilter(filter)
                    .setInterval(interval)
                    .build();

            long totalUnacked = 0;
            for (TimeSeries ts : metricServiceClient.listTimeSeries(request).iterateAll()) {
                if (!ts.getPointsList().isEmpty()) {
                    // Sum across all regions
                    totalUnacked += ts.getPoints(0).getValue().getInt64Value();
                }
            }

            if (totalUnacked == 0) {
                logger.info("No unacked messages found for subscription: " + subscriptionId);
            }

            return totalUnacked;
        } catch (IOException | ApiException e) {
            logger.log(Level.SEVERE, "Error reading unacked messages metric: " + e.getMessage(), e);
            return -1;
        }
    }

    /**
     * Reads the oldest unacked message age for a Pub/Sub subscription (regional metric).
     *
     * @param subscriptionId Your Pub/Sub subscription ID.
     * @return The oldest unacked message age in seconds, or -1 if an error occurs.
     */
    public long getOldestUnackedMessageAge(String subscriptionId) {
        try (MetricServiceClient metricServiceClient = MetricServiceClient.create()) {
            long nowMillis = System.currentTimeMillis();
            TimeInterval interval = TimeInterval.newBuilder()
                    .setEndTime(Timestamps.fromMillis(nowMillis))
                    .setStartTime(Timestamps.fromMillis(nowMillis - (60 * 5 * 1000))) // 5 minutes ago
                    .build();

            String filter = String.format(
                    "metric.type=\"pubsub.googleapis.com/subscription/oldest_unacked_message_age_by_region\" AND resource.labels.subscription_id=\"%s\"",
                    subscriptionId
            );

            ListTimeSeriesRequest request = ListTimeSeriesRequest.newBuilder()
                    .setName(ProjectName.of(projectId).toString())
                    .setFilter(filter)
                    .setInterval(interval)
                    .build();

            long maxAge = 0;
            for (TimeSeries ts : metricServiceClient.listTimeSeries(request).iterateAll()) {
                if (!ts.getPointsList().isEmpty()) {
                    // Get the maximum age across all regions
                    long age = ts.getPoints(0).getValue().getInt64Value();
                    if (age > maxAge) {
                        maxAge = age;
                    }
                }
            }

            return maxAge;
        } catch (IOException | ApiException e) {
            logger.log(Level.SEVERE, "Error reading oldest message age metric: " + e.getMessage(), e);
            return -1;
        }
    }

    /**
     * Gets comprehensive metrics for a subscription.
     */
    public PubSubMetrics getMetrics(String subscriptionId) {
        long unackedMessages = getUnackedMessages(subscriptionId);
        long oldestMessageAge = getOldestUnackedMessageAge(subscriptionId);
        return new PubSubMetrics(unackedMessages, oldestMessageAge);
    }

    public static class PubSubMetrics {
        private final long unackedMessages;
        private final long oldestMessageAgeSeconds;

        public PubSubMetrics(long unackedMessages, long oldestMessageAgeSeconds) {
            this.unackedMessages = unackedMessages;
            this.oldestMessageAgeSeconds = oldestMessageAgeSeconds;
        }

        public long getUnackedMessages() {
            return unackedMessages;
        }

        public long getOldestMessageAgeSeconds() {
            return oldestMessageAgeSeconds;
        }
    }
}
