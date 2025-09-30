# Cloud Monitoring Autoscaler

A Spring Boot application that automatically scales Google Cloud Run Worker Pools based on Pub/Sub subscription metrics. Implements intelligent autoscaling following Google Cloud's best practices for Pub/Sub-driven workloads.

## Features

- **Intelligent Autoscaling**: Automatically scales worker pools based on Pub/Sub queue depth and message age
- **Regional Metrics**: Uses `num_unacked_messages_by_region` and `oldest_unacked_message_age_by_region` to avoid self-referential loops
- **Configurable Thresholds**: Customizable min/max instances, messages per instance, cooldown periods
- **Aggressive Scale-Up**: Applies urgency factor when messages exceed age threshold
- **Conservative Scale-Down**: Prevents thrashing with cooldown periods
- **REST API**: Manual control and monitoring endpoints
- **Health Checks**: Spring Boot Actuator integration
- **100% Test Coverage**: Comprehensive integration tests

## Architecture

```
┌─────────────────┐
│   Pub/Sub       │
│   Subscription  │
└────────┬────────┘
         │ Metrics (every 60s)
         ▼
┌─────────────────────────────────┐
│  Spring Boot Autoscaler         │
│  ┌──────────────────────────┐   │
│  │  ScheduledAutoscaler     │   │
│  │  (Periodic Evaluation)   │   │
│  └──────────┬───────────────┘   │
│             ▼                    │
│  ┌──────────────────────────┐   │
│  │  AutoscalingService      │   │
│  │  (Decision Logic)        │   │
│  └──────────┬───────────────┘   │
│             ▼                    │
│  ┌──────────────────────────┐   │
│  │  WorkerPoolManager       │   │
│  │  (Cloud Run API)         │   │
│  └──────────┬───────────────┘   │
└─────────────┼───────────────────┘
              ▼
     ┌────────────────┐
     │  Cloud Run     │
     │  Worker Pool   │
     └────────────────┘
```

## Prerequisites

- **Java 21** or higher
- **Gradle 8.14** (included via wrapper)
- **Google Cloud Project** with:
  - Cloud Run API enabled
  - Cloud Monitoring API enabled
  - Pub/Sub subscription configured
  - Application Default Credentials (ADC) set up

## Quick Start

### 1. Clone and Configure

```bash
git clone <your-repo-url>
cd CloudMonitoringAutoscaler
```

### 2. Set Up Configuration

Copy the example configuration and fill in your values:

```bash
cp src/main/resources/application.yml.example src/main/resources/application.yml
```

Edit `application.yml`:

```yaml
gcp:
  project-id: your-gcp-project-id
  location: us-central1
  worker-pool-name: your-worker-pool-name

pubsub:
  subscription-id: your-subscription-id
```

### 3. Authenticate with Google Cloud

```bash
gcloud auth application-default login
```

### 4. Run the Application

```bash
./gradlew bootRun
```

The application will start on port 8080 and begin autoscaling automatically.

## Configuration Reference

| Property | Description | Default |
|----------|-------------|---------|
| `gcp.project-id` | Google Cloud project ID | - |
| `gcp.location` | Worker pool location | `us-central1` |
| `gcp.worker-pool-name` | Name of worker pool to scale | - |
| `pubsub.subscription-id` | Pub/Sub subscription to monitor | - |
| `autoscaler.enabled` | Enable automatic scaling | `true` |
| `autoscaler.poll-interval-ms` | Polling interval in milliseconds | `60000` (1 min) |
| `autoscaler.min-instances` | Minimum instances (never scale below) | `1` |
| `autoscaler.max-instances` | Maximum instances cap | `10` |
| `autoscaler.messages-per-instance` | Target messages per worker | `100` |
| `autoscaler.max-message-age-seconds` | Age threshold for aggressive scaling | `300` (5 min) |
| `autoscaler.cooldown-ms` | Cooldown between scale operations | `120000` (2 min) |

## REST API Endpoints

### Manual Operations

**Get Worker Pool Status**
```bash
curl http://localhost:8080/api/status/{workerPoolName}
```

**Manually Scale Up**
```bash
curl -X POST http://localhost:8080/api/scale/{workerPoolName}
```

**Get Pub/Sub Metrics**
```bash
curl http://localhost:8080/api/metrics
```

### Autoscaler Control

**Get Autoscaler Status**
```bash
curl http://localhost:8080/api/autoscaler/status
```

**Evaluate Scaling (Dry Run)**
```bash
curl -X POST http://localhost:8080/api/autoscaler/evaluate/{workerPoolName}
```

**Start/Stop Autoscaler**
```bash
curl -X POST http://localhost:8080/api/autoscaler/start
curl -X POST http://localhost:8080/api/autoscaler/stop
```

### Health Check

```bash
curl http://localhost:8080/actuator/health
```

## Development

### Running Tests

```bash
./gradlew test
```

All 18 integration tests verify real API interactions with Google Cloud services.

### Building

```bash
./gradlew build
```

### Creating Executable JAR

```bash
./gradlew bootJar
```

Output: `build/libs/CloudMonitoringAutoscaler-1.0-SNAPSHOT.jar`

Run with:
```bash
java -jar build/libs/CloudMonitoringAutoscaler-1.0-SNAPSHOT.jar
```

## Scaling Algorithm

The autoscaler follows Google Cloud's best practices:

1. **Regional Metrics**: Uses `num_unacked_messages_by_region` and `oldest_unacked_message_age_by_region`
2. **Never Scales to Zero**: Maintains minimum instance count to prevent self-referential loops
3. **Aggressive Scale-Up**: When message age exceeds threshold, applies 1.5x urgency factor
4. **Conservative Scale-Down**: Full cooldown period before scaling down
5. **Bounded Scaling**: Respects min/max instance limits
6. **Cooldown Handling**: Prevents thrashing with configurable cooldown periods

**Formula:**
```
desired_instances = ceil(unacked_messages / messages_per_instance)

if oldest_message_age > max_message_age_seconds:
    desired_instances = ceil(desired_instances * 1.5)

desired_instances = max(min_instances, min(desired_instances, max_instances))
```

## Deployment

### Docker (Optional)

Create a `Dockerfile`:

```dockerfile
FROM openjdk:21-jdk-slim
COPY build/libs/CloudMonitoringAutoscaler-1.0-SNAPSHOT.jar app.jar
ENTRYPOINT ["java","-jar","/app.jar"]
```

Build and run:
```bash
docker build -t cloud-autoscaler .
docker run -p 8080:8080 \
  -v ~/.config/gcloud:/root/.config/gcloud \
  cloud-autoscaler
```

### Cloud Run

Deploy the autoscaler itself to Cloud Run:

```bash
gcloud run deploy cloud-autoscaler \
  --source . \
  --region us-central1 \
  --allow-unauthenticated
```

## Permissions Required

The service account needs:

- `monitoring.timeSeries.list` - For reading Pub/Sub metrics
- `run.workerPools.get` - For reading worker pool configuration
- `run.workerPools.update` - For scaling worker pools

## Troubleshooting

**Tests failing with authentication errors:**
```bash
gcloud auth application-default login
```

**Autoscaler not scaling:**
- Check `GET /api/autoscaler/status` for errors
- Verify `gcp.worker-pool-name` is configured
- Ensure autoscaler is enabled

**"long overflow" error:**
- Fixed in latest version - update dependencies

## Contributing

1. Fork the repository
2. Create a feature branch
3. Run tests: `./gradlew test`
4. Submit a pull request

## License

MIT License - see LICENSE file for details

## Acknowledgments

Built following [Google Cloud's Pub/Sub Autoscaling Best Practices](https://cloud.google.com/pubsub/docs/metrics-autoscaling-best-practices)