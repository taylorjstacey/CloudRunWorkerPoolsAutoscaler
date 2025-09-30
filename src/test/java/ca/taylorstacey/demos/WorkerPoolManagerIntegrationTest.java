package ca.taylorstacey.demos;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class WorkerPoolManagerIntegrationTest {

    @Autowired
    private WorkerPoolManager workerPoolManager;

    @Test
    public void testGetWorkerPool() throws IOException {
        JsonObject workerPool = workerPoolManager.getWorkerPool("banana-pool");

        assertNotNull(workerPool, "Worker pool should be found");
        assertTrue(workerPool.has("scaling"), "Worker pool should have scaling configuration");
        assertTrue(workerPool.getAsJsonObject("scaling").has("manualInstanceCount"),
                "Scaling should have manualInstanceCount");

        int instanceCount = workerPool.getAsJsonObject("scaling").get("manualInstanceCount").getAsInt();
        assertTrue(instanceCount >= 0, "Instance count should be non-negative");

        System.out.println("Current instance count: " + instanceCount);
    }

    @Test
    public void testGetWorkerPoolNotFound() {
        // Non-existent worker pools will throw IOException, not return null
        assertThrows(IOException.class, () -> {
            workerPoolManager.getWorkerPool("nonexistent-pool");
        }, "Non-existent worker pool should throw IOException");
    }
}