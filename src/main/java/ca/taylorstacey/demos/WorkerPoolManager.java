package ca.taylorstacey.demos;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Collections;

@Service
public class WorkerPoolManager {

    private final String projectId;
    private final String location;
    private final OkHttpClient client = new OkHttpClient();
    private final Gson gson = new Gson();

    public WorkerPoolManager(
            @Value("${gcp.project-id}") String projectId,
            @Value("${gcp.location}") String location) {
        this.projectId = projectId;
        this.location = location;
    }

    public JsonObject getWorkerPool(String workerPoolName) throws IOException {
        String url = String.format("https://run.googleapis.com/v2/projects/%s/locations/%s/workerPools/%s",
                projectId, location, workerPoolName);

        Request request = new Request.Builder()
                .url(url)
                .get()
                .addHeader("Authorization", "Bearer " + getAccessToken().getTokenValue())
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to get worker pool: " + response.message());
            }
            return gson.fromJson(response.body().string(), JsonObject.class);
        }
    }

    public JsonObject updateWorkerPool(String workerPoolName, int newInstanceCount) throws IOException {
        String url = String.format("https://run.googleapis.com/v2/projects/%s/locations/%s/workerPools/%s?updateMask=scaling.manualInstanceCount",
                projectId, location, workerPoolName);

        JsonObject scaling = new JsonObject();
        scaling.addProperty("manualInstanceCount", newInstanceCount);

        JsonObject payload = new JsonObject();
        payload.add("scaling", scaling);
        String payloadString = payload.toString();

        RequestBody body = RequestBody.create(payloadString, MediaType.get("application/json"));

        Request request = new Request.Builder()
                .url(url)
                .patch(body)
                .addHeader("Authorization", "Bearer " + getAccessToken().getTokenValue())
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to update worker pool: " + response.message());
            }
            return gson.fromJson(response.body().string(), JsonObject.class);
        }
    }

    public void waitForOperation(String operationName) throws IOException, InterruptedException {
        String url = String.format("https://run.googleapis.com/v2/%s", operationName);

        while (true) {
            Request request = new Request.Builder()
                    .url(url)
                    .get()
                    .addHeader("Authorization", "Bearer " + getAccessToken().getTokenValue())
                    .build();

            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    throw new IOException("Failed to get operation: " + response.message());
                }
                JsonObject operation = gson.fromJson(response.body().string(), JsonObject.class);
                if (operation.has("done") && operation.get("done").getAsBoolean()) {
                    if (operation.has("error")) {
                        throw new IOException("Operation failed: " + operation.get("error").toString());
                    }
                    break;
                }
            }
            Thread.sleep(5000); // Poll every 5 seconds
        }
    }

    private AccessToken getAccessToken() throws IOException {
        GoogleCredentials credentials = GoogleCredentials.getApplicationDefault();
        if (credentials.createScopedRequired()) {
            credentials = credentials.createScoped(Collections.singletonList("https://www.googleapis.com/auth/cloud-platform"));
        }
        credentials.refreshIfExpired();
        return credentials.getAccessToken();
    }
}
