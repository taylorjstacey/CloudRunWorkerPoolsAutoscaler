package ca.taylorstacey.demos;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class AutoscalingServiceIntegrationTest {

    @Autowired
    private AutoscalingService autoscalingService;

    @Value("${gcp.worker-pool-name}")
    private String workerPoolName;

    @Value("${autoscaler.min-instances}")
    private int minInstances;

    @Value("${autoscaler.max-instances}")
    private int maxInstances;

    @Test
    public void testEvaluateScaling() {
        AutoscalingService.ScalingDecision decision = autoscalingService.evaluateScaling(workerPoolName);

        assertNotNull(decision, "Scaling decision should not be null");
        assertNotNull(decision.getAction(), "Scaling action should not be null");
        assertTrue(decision.getCurrentInstances() >= 0, "Current instances should be non-negative");
        assertTrue(decision.getDesiredInstances() >= minInstances,
                "Desired instances should be at least min instances");
        assertTrue(decision.getDesiredInstances() <= maxInstances,
                "Desired instances should not exceed max instances");
        assertNotNull(decision.getReason(), "Decision reason should not be null");

        System.out.println("Scaling Decision:");
        System.out.println("  Action: " + decision.getAction());
        System.out.println("  Current: " + decision.getCurrentInstances());
        System.out.println("  Desired: " + decision.getDesiredInstances());
        System.out.println("  Reason: " + decision.getReason());
        System.out.println("  Unacked Messages: " + decision.getUnackedMessages());
        System.out.println("  Oldest Message Age: " + decision.getOldestMessageAge() + "s");
    }

    @Test
    public void testEvaluateScalingNonExistentPool() {
        AutoscalingService.ScalingDecision decision = autoscalingService.evaluateScaling("nonexistent-pool");

        assertNotNull(decision, "Should return a decision even for non-existent pool");
        assertEquals(AutoscalingService.ScalingAction.NO_ACTION, decision.getAction(),
                "Should return NO_ACTION for non-existent pool");
        assertTrue(decision.getReason().toLowerCase().contains("not found") ||
                   decision.getReason().toLowerCase().contains("error"),
                   "Reason should mention pool not found or error");
    }

    @Test
    public void testExecuteScalingNoAction() {
        // Create a NO_ACTION decision
        AutoscalingService.ScalingDecision noActionDecision =
                new AutoscalingService.ScalingDecision(
                        AutoscalingService.ScalingAction.NO_ACTION, 1, 1, "Test no action");

        boolean result = autoscalingService.executeScaling(workerPoolName, noActionDecision);

        assertTrue(result, "NO_ACTION should execute successfully");
    }

    @Test
    public void testScalingBounds() {
        AutoscalingService.ScalingDecision decision = autoscalingService.evaluateScaling(workerPoolName);

        // Verify bounds are respected
        assertTrue(decision.getDesiredInstances() >= minInstances,
                "Should never suggest scaling below min instances");
        assertTrue(decision.getDesiredInstances() <= maxInstances,
                "Should never suggest scaling above max instances");
    }
}