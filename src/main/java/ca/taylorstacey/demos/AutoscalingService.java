package ca.taylorstacey.demos;

import com.google.gson.JsonObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.logging.Logger;

@Service
public class AutoscalingService {

    private static final Logger logger = Logger.getLogger(AutoscalingService.class.getName());

    private final MetricReader metricReader;
    private final WorkerPoolManager workerPoolManager;

    @Value("${pubsub.subscription-id}")
    private String subscriptionId;

    @Value("${autoscaler.min-instances}")
    private int minInstances;

    @Value("${autoscaler.max-instances}")
    private int maxInstances;

    @Value("${autoscaler.messages-per-instance}")
    private int messagesPerInstance;

    @Value("${autoscaler.max-message-age-seconds}")
    private long maxMessageAgeSeconds;

    @Value("${autoscaler.cooldown-ms}")
    private long cooldownMs;

    private Instant lastScaleTime = Instant.MIN;
    private ScalingDecision lastDecision = null;

    public AutoscalingService(MetricReader metricReader, WorkerPoolManager workerPoolManager) {
        this.metricReader = metricReader;
        this.workerPoolManager = workerPoolManager;
    }

    /**
     * Evaluates metrics and determines if scaling is needed.
     * Returns a scaling decision with the recommended action.
     */
    public ScalingDecision evaluateScaling(String workerPoolName) {
        try {
            // Get current state
            JsonObject workerPool = workerPoolManager.getWorkerPool(workerPoolName);
            if (workerPool == null) {
                logger.warning("Worker pool not found: " + workerPoolName);
                return new ScalingDecision(ScalingAction.NO_ACTION, 0, 0, "Worker pool not found");
            }

            int currentInstances = workerPool.getAsJsonObject("scaling").get("manualInstanceCount").getAsInt();

            // Get metrics
            MetricReader.PubSubMetrics metrics = metricReader.getMetrics(subscriptionId);
            long unackedMessages = metrics.getUnackedMessages();
            long oldestMessageAge = metrics.getOldestMessageAgeSeconds();

            // Check if metrics are valid
            if (unackedMessages < 0) {
                logger.warning("Unable to fetch metrics, maintaining current instance count");
                return new ScalingDecision(ScalingAction.NO_ACTION, currentInstances, currentInstances,
                        "Metrics unavailable");
            }

            // Calculate desired instances based on queue depth
            int desiredInstances = calculateDesiredInstances(unackedMessages, oldestMessageAge);

            // Apply bounds
            desiredInstances = Math.max(minInstances, Math.min(maxInstances, desiredInstances));

            // Determine action
            ScalingAction action;
            String reason;

            if (desiredInstances > currentInstances) {
                action = ScalingAction.SCALE_UP;
                reason = String.format("Queue depth: %d messages, Target: %d per instance, Age: %ds",
                        unackedMessages, messagesPerInstance, oldestMessageAge);
            } else if (desiredInstances < currentInstances) {
                action = ScalingAction.SCALE_DOWN;
                reason = String.format("Queue depth: %d messages, Target: %d per instance",
                        unackedMessages, messagesPerInstance);
            } else {
                action = ScalingAction.NO_ACTION;
                reason = "Current instances match desired";
            }

            ScalingDecision decision = new ScalingDecision(action, currentInstances, desiredInstances, reason);
            decision.setUnackedMessages(unackedMessages);
            decision.setOldestMessageAge(oldestMessageAge);

            return decision;

        } catch (IOException e) {
            logger.severe("Error evaluating scaling: " + e.getMessage());
            return new ScalingDecision(ScalingAction.NO_ACTION, 0, 0, "Error: " + e.getMessage());
        }
    }

    /**
     * Executes a scaling decision if not in cooldown period.
     */
    public boolean executeScaling(String workerPoolName, ScalingDecision decision) {
        if (decision.getAction() == ScalingAction.NO_ACTION) {
            logger.info("No scaling action needed for " + workerPoolName);
            return true;
        }

        // Check cooldown
        Instant now = Instant.now();
        long timeSinceLastScale = now.toEpochMilli() - lastScaleTime.toEpochMilli();

        if (timeSinceLastScale < cooldownMs && decision.getAction() == ScalingAction.SCALE_DOWN) {
            logger.info(String.format("Skipping scale down due to cooldown. Time since last scale: %dms",
                    timeSinceLastScale));
            return false;
        }

        // For scale up with urgent messages, ignore cooldown
        boolean isUrgent = decision.getOldestMessageAge() > maxMessageAgeSeconds;
        if (decision.getAction() == ScalingAction.SCALE_UP && !isUrgent && timeSinceLastScale < cooldownMs / 2) {
            logger.info(String.format("Skipping scale up due to cooldown. Time since last scale: %dms",
                    timeSinceLastScale));
            return false;
        }

        try {
            logger.info(String.format("Executing scaling: %s from %d to %d instances. Reason: %s",
                    decision.getAction(), decision.getCurrentInstances(),
                    decision.getDesiredInstances(), decision.getReason()));

            JsonObject operation = workerPoolManager.updateWorkerPool(
                    workerPoolName, decision.getDesiredInstances());
            workerPoolManager.waitForOperation(operation.get("name").getAsString());

            lastScaleTime = now;
            lastDecision = decision;

            logger.info(String.format("Successfully scaled worker pool %s to %d instances",
                    workerPoolName, decision.getDesiredInstances()));
            return true;

        } catch (IOException | InterruptedException e) {
            logger.severe("Error executing scaling: " + e.getMessage());
            return false;
        }
    }

    /**
     * Calculates desired instances based on queue depth and message age.
     */
    private int calculateDesiredInstances(long unackedMessages, long oldestMessageAge) {
        if (unackedMessages == 0) {
            return minInstances;
        }

        // Base calculation: ceil(messages / messages_per_instance)
        int baseInstances = (int) Math.ceil((double) unackedMessages / messagesPerInstance);

        // If messages are old, scale up more aggressively
        if (oldestMessageAge > maxMessageAgeSeconds) {
            double urgencyFactor = 1.5;
            baseInstances = (int) Math.ceil(baseInstances * urgencyFactor);
            logger.info(String.format("Applying urgency factor due to old messages (age: %ds)",
                    oldestMessageAge));
        }

        return baseInstances;
    }

    public ScalingDecision getLastDecision() {
        return lastDecision;
    }

    public Instant getLastScaleTime() {
        return lastScaleTime;
    }

    /**
     * Represents a scaling decision with context.
     */
    public static class ScalingDecision {
        private final ScalingAction action;
        private final int currentInstances;
        private final int desiredInstances;
        private final String reason;
        private long unackedMessages;
        private long oldestMessageAge;

        public ScalingDecision(ScalingAction action, int currentInstances,
                               int desiredInstances, String reason) {
            this.action = action;
            this.currentInstances = currentInstances;
            this.desiredInstances = desiredInstances;
            this.reason = reason;
        }

        public ScalingAction getAction() {
            return action;
        }

        public int getCurrentInstances() {
            return currentInstances;
        }

        public int getDesiredInstances() {
            return desiredInstances;
        }

        public String getReason() {
            return reason;
        }

        public long getUnackedMessages() {
            return unackedMessages;
        }

        public void setUnackedMessages(long unackedMessages) {
            this.unackedMessages = unackedMessages;
        }

        public long getOldestMessageAge() {
            return oldestMessageAge;
        }

        public void setOldestMessageAge(long oldestMessageAge) {
            this.oldestMessageAge = oldestMessageAge;
        }
    }

    public enum ScalingAction {
        SCALE_UP,
        SCALE_DOWN,
        NO_ACTION
    }
}