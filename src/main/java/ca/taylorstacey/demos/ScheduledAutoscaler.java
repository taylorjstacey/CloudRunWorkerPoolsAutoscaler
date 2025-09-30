package ca.taylorstacey.demos;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

@Component
@RestController
@RequestMapping("/api/autoscaler")
public class ScheduledAutoscaler {

    private static final Logger logger = Logger.getLogger(ScheduledAutoscaler.class.getName());

    private final AutoscalingService autoscalingService;
    private final AtomicBoolean enabled = new AtomicBoolean(true);

    @Value("${autoscaler.enabled}")
    private boolean autoStartEnabled;

    @Value("${gcp.worker-pool-name:#{null}}")
    private String workerPoolName;

    private AutoscalingService.ScalingDecision lastDecision = null;
    private Instant lastEvaluationTime = null;
    private String lastError = null;

    public ScheduledAutoscaler(AutoscalingService autoscalingService) {
        this.autoscalingService = autoscalingService;
    }

    @Scheduled(fixedDelayString = "${autoscaler.poll-interval-ms}")
    public void evaluateAndScale() {
        if (!enabled.get()) {
            return;
        }

        if (workerPoolName == null || workerPoolName.isEmpty()) {
            if (lastError == null || !lastError.equals("No worker pool configured")) {
                logger.warning("Autoscaler enabled but no worker pool name configured. " +
                        "Set gcp.worker-pool-name in application.yml");
                lastError = "No worker pool configured";
            }
            return;
        }

        try {
            lastEvaluationTime = Instant.now();
            lastError = null;

            logger.info(String.format("Evaluating scaling for worker pool: %s", workerPoolName));

            AutoscalingService.ScalingDecision decision = autoscalingService.evaluateScaling(workerPoolName);
            lastDecision = decision;

            logger.info(String.format("Scaling decision: %s (current: %d, desired: %d) - %s",
                    decision.getAction(), decision.getCurrentInstances(),
                    decision.getDesiredInstances(), decision.getReason()));

            if (decision.getAction() != AutoscalingService.ScalingAction.NO_ACTION) {
                boolean success = autoscalingService.executeScaling(workerPoolName, decision);
                if (!success) {
                    logger.warning("Scaling execution was skipped or failed");
                }
            }

        } catch (Exception e) {
            lastError = e.getMessage();
            logger.severe("Error during autoscaling evaluation: " + e.getMessage());
            e.printStackTrace();
        }
    }

    @PostMapping("/start")
    public Map<String, Object> startAutoscaler() {
        enabled.set(true);
        logger.info("Autoscaler started");

        Map<String, Object> response = new HashMap<>();
        response.put("status", "started");
        response.put("workerPoolName", workerPoolName);
        return response;
    }

    @PostMapping("/stop")
    public Map<String, Object> stopAutoscaler() {
        enabled.set(false);
        logger.info("Autoscaler stopped");

        Map<String, Object> response = new HashMap<>();
        response.put("status", "stopped");
        return response;
    }

    @GetMapping("/status")
    public Map<String, Object> getStatus() {
        Map<String, Object> response = new HashMap<>();
        response.put("enabled", enabled.get());
        response.put("workerPoolName", workerPoolName);
        response.put("lastEvaluationTime", lastEvaluationTime != null ? lastEvaluationTime.toString() : null);

        if (lastDecision != null) {
            Map<String, Object> decisionInfo = new HashMap<>();
            decisionInfo.put("action", lastDecision.getAction());
            decisionInfo.put("currentInstances", lastDecision.getCurrentInstances());
            decisionInfo.put("desiredInstances", lastDecision.getDesiredInstances());
            decisionInfo.put("reason", lastDecision.getReason());
            decisionInfo.put("unackedMessages", lastDecision.getUnackedMessages());
            decisionInfo.put("oldestMessageAge", lastDecision.getOldestMessageAge());
            response.put("lastDecision", decisionInfo);
        }

        if (autoscalingService.getLastScaleTime() != null &&
                !autoscalingService.getLastScaleTime().equals(Instant.MIN)) {
            response.put("lastScaleTime", autoscalingService.getLastScaleTime().toString());
        }

        if (lastError != null) {
            response.put("lastError", lastError);
        }

        return response;
    }

    @PostMapping("/evaluate/{workerPoolName}")
    public Map<String, Object> evaluateNow(@PathVariable String workerPoolName) {
        AutoscalingService.ScalingDecision decision = autoscalingService.evaluateScaling(workerPoolName);

        Map<String, Object> response = new HashMap<>();
        response.put("action", decision.getAction());
        response.put("currentInstances", decision.getCurrentInstances());
        response.put("desiredInstances", decision.getDesiredInstances());
        response.put("reason", decision.getReason());
        response.put("unackedMessages", decision.getUnackedMessages());
        response.put("oldestMessageAge", decision.getOldestMessageAge());

        return response;
    }
}