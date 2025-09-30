# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

This is a Spring Boot web service that automatically scales Google Cloud Run Worker Pools based on Pub/Sub subscription metrics. The application uses intelligent autoscaling based on Google Cloud's best practices for Pub/Sub-driven workloads.

**Key Components:**
- `AutoscalerApplication.java` - Spring Boot entry point with scheduling enabled
- `WorkerPoolManager.java` - Manages Cloud Run Worker Pools via REST API (uses OkHttp with OAuth2)
- `MetricReader.java` - Queries Google Cloud Monitoring API for regional Pub/Sub metrics
- `AutoscalingService.java` - Intelligent scaling algorithm with cooldown and urgency handling
- `ScheduledAutoscaler.java` - Periodic evaluation and execution of scaling decisions
- `AutoscalerController.java` - REST API for manual operations and metrics
- `CloudRunServiceManager.java` - Alternative implementation for Cloud Run Services (inactive)

**Architecture:**
The application uses a scheduled task that periodically:
1. Fetches `num_unacked_messages_by_region` and `oldest_unacked_message_age_by_region` metrics
2. Calculates desired instance count based on configurable thresholds
3. Applies scaling decision with cooldown periods (aggressive scale-up, conservative scale-down)
4. Never scales below configured minimum (prevents self-referential scaling loops)

## Build and Run Commands

**Build the project:**
```bash
./gradlew build
```

**Run Spring Boot application:**
```bash
./gradlew bootRun
```

**Build executable JAR:**
```bash
./gradlew bootJar
```
Output: `build/libs/CloudMonitoringAutoscaler-1.0-SNAPSHOT.jar`

**Run JAR:**
```bash
java -jar build/libs/CloudMonitoringAutoscaler-1.0-SNAPSHOT.jar
```

**Run tests:**
```bash
./gradlew test
```

The application starts on port 8080 by default.

## Configuration

All configuration is in `src/main/resources/application.yml`:

**Required settings:**
- `gcp.project-id` - Your Google Cloud project ID
- `gcp.location` - Worker pool location (e.g., us-central1)
- `gcp.worker-pool-name` - Name of the worker pool to autoscale
- `pubsub.subscription-id` - Pub/Sub subscription to monitor

**Autoscaler settings:**
- `autoscaler.enabled` - Enable/disable automatic scaling (default: true)
- `autoscaler.poll-interval-ms` - How often to evaluate scaling (default: 60000 = 1 minute)
- `autoscaler.min-instances` - Minimum instances, never scale below this (default: 1)
- `autoscaler.max-instances` - Maximum instances cap (default: 10)
- `autoscaler.messages-per-instance` - Target messages per worker (default: 100)
- `autoscaler.max-message-age-seconds` - Age threshold for aggressive scaling (default: 300)
- `autoscaler.cooldown-ms` - Cooldown between scale operations (default: 120000 = 2 minutes)

## REST API Endpoints

**Manual Operations:**
- `POST /api/scale/{workerPoolName}` - Manually increment instances
- `GET /api/status/{workerPoolName}` - Get current instance count
- `GET /api/metrics` - Get current Pub/Sub metrics for configured subscription
- `GET /api/metrics/{subscriptionId}` - Get metrics for specific subscription

**Autoscaler Control:**
- `POST /api/autoscaler/start` - Enable automatic scaling
- `POST /api/autoscaler/stop` - Disable automatic scaling
- `GET /api/autoscaler/status` - Get autoscaler state and last decision
- `POST /api/autoscaler/evaluate/{workerPoolName}` - Evaluate scaling without executing

**Health Check:**
- `GET /actuator/health` - Spring Boot health endpoint

## Google Cloud Authentication

The application requires Google Cloud credentials with the following permissions:
- `monitoring.timeSeries.list` - For reading Pub/Sub metrics
- `run.workerPools.get` - For reading worker pool configuration
- `run.workerPools.update` - For scaling worker pools

Authentication is handled via Application Default Credentials (ADC). Set up credentials using:
```bash
gcloud auth application-default login
```

## Scaling Algorithm

The autoscaler follows Google Cloud's best practices:
1. **Uses regional metrics** - `num_unacked_messages_by_region` and `oldest_unacked_message_age_by_region`
2. **Never scales to zero** - Maintains minimum instance count to prevent self-referential loops
3. **Aggressive scale-up** - When message age exceeds threshold, applies 1.5x urgency factor
4. **Conservative scale-down** - Full cooldown period before scaling down
5. **Bounded scaling** - Respects min/max instance limits
6. **Cooldown handling** - Prevents thrashing with configurable cooldown periods