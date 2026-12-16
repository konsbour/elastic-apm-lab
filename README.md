# elastic-apm-lab

[![ci](https://github.com/konsbour/elastic-apm-lab/actions/workflows/ci.yml/badge.svg)](https://github.com/konsbour/elastic-apm-lab/actions/workflows/ci.yml)

A local lab that runs **Elasticsearch, Kibana and APM Server** with Docker Compose, plus a small **Spring Boot** service instrumented with the **Elastic APM Java agent**. A traffic generator calls the service in a loop, so Kibana shows real latency, throughput, errors and distributed traces within a minute of start-up.

It is a hands-on way to see how the agent attaches to a JVM, how data flows from the agent through APM Server into Elasticsearch data streams, and what each Kibana view is useful for when investigating an incident.

## Architecture

```mermaid
flowchart LR
    T[traffic<br/>curl loop] -->|HTTP| A[app<br/>Spring Boot + APM agent]
    A -->|traces, errors, metrics| P[APM Server :8200]
    P -->|bulk index| E[(Elasticsearch :9200)]
    K[Kibana :5601] -->|queries| E
```

| Service | Image | Port | Role |
|---|---|---|---|
| `elasticsearch` | `elasticsearch:${ELASTIC_VERSION}` | 9200 | Single-node cluster that stores the APM data streams |
| `kibana` | `kibana:${ELASTIC_VERSION}` | 5601 | APM / Observability UI |
| `apm-server` | `apm-server:${ELASTIC_VERSION}` | 8200 | Receives agent data and writes it to Elasticsearch |
| `app` | built from `./app` | 8080 | Spring Boot service with the APM Java agent attached via `-javaagent` |
| `traffic` | `curlimages/curl` | – | Calls every endpoint every 2 seconds |

All Elastic images use the same version, set once in [`.env`](.env).

## Quick start

**Requirements:** Docker with Compose v2, about 4 GB of RAM for Docker.

On Linux or WSL2, Elasticsearch needs a higher memory-map limit:

```bash
sudo sysctl -w vm.max_map_count=262144
```

Start the lab:

```bash
git clone https://github.com/konsbour/elastic-apm-lab.git
cd elastic-apm-lab
docker compose up -d --build
docker compose ps            # wait until elasticsearch and kibana show "healthy"
```

Check that everything works and that data is arriving:

```bash
bash scripts/check.sh
```

```
Service health
  [OK]   Elasticsearch cluster is green or yellow
  [OK]   Kibana status is available
  [OK]   APM Server answers
  [OK]   App actuator health is UP

APM data in Elasticsearch
  [OK]   Trace documents: ...
  [OK]   Error documents: ...
```

The same check runs in CI: every push starts the full stack on a GitHub Actions runner and waits until `check.sh` passes (see [`ci.yml`](.github/workflows/ci.yml)).

Then open **Kibana → Observability → Applications → Service inventory**: <http://localhost:5601/app/apm/services> and select `apm-lab-app`.

## What each endpoint produces

| Endpoint | Behaviour | Where to look in Kibana |
|---|---|---|
| `GET /api/hello` | Fast response | Throughput, baseline latency |
| `GET /api/slow` | Sleeps 100–1500 ms | Latency distribution, p95 / p99 |
| `GET /api/fail` | Throws an exception ~30% of the time | Errors tab, failed transaction rate |
| `GET /api/orders/{id}` | Wraps a simulated DB call in a custom span (`db / simulated / query`) | Trace waterfall of a single transaction |

The custom span uses the agent's public API (`co.elastic.apm:apm-agent-api`); see [`DemoController.java`](app/src/main/java/dev/konsbour/apmlab/DemoController.java).

## How the agent is attached

The [`Dockerfile`](app/Dockerfile) is multi-stage:

1. **Build stage:** Maven compiles the Spring Boot jar.
2. **Run stage:** a JRE image downloads the Elastic APM agent jar from Maven Central and starts the app with `java -javaagent:/app/elastic-apm-agent.jar -jar app.jar`, as a non-root user.

The agent reads its configuration from environment variables set in `docker-compose.yml`:

| Variable | Value | Purpose |
|---|---|---|
| `ELASTIC_APM_SERVICE_NAME` | `apm-lab-app` | Service name in Kibana |
| `ELASTIC_APM_SERVER_URL` | `http://apm-server:8200` | Where the agent sends data |
| `ELASTIC_APM_ENVIRONMENT` | `lab` | Environment filter in Kibana |
| `ELASTIC_APM_APPLICATION_PACKAGES` | `dev.konsbour.apmlab` | Marks app frames in stack traces |
| `ELASTIC_APM_TRANSACTION_SAMPLE_RATE` | `1.0` | Keep every transaction (lab only) |

## Useful commands

```bash
# Where the APM data lands (data streams created by Elasticsearch)
curl -s 'localhost:9200/_data_stream/traces-apm*,logs-apm*,metrics-apm*?filter_path=data_streams.name' 

# Count error documents
curl -s 'localhost:9200/logs-apm.error*/_count'

# Follow the logs of one service
docker compose logs -f apm-server

# Stop the lab (keeps data) / remove everything including data
docker compose down
docker compose down -v
```

## Security

This is a **local lab**: Elasticsearch security is disabled (`xpack.security.enabled=false`) and APM Server accepts data without a secret token, so the setup stays short and readable. A setup beyond a laptop should:

- enable Elasticsearch security with TLS and built-in user passwords,
- give APM Server its own API key with only the privileges it needs,
- require a secret token or API key from APM agents,
- lower `ELASTIC_APM_TRANSACTION_SAMPLE_RATE` to control data volume.

## Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| `elasticsearch` exits with code 137 | Not enough memory for Docker | Give Docker more RAM or lower `ES_HEAP` in `.env` |
| `max virtual memory areas vm.max_map_count [65530] is too low` | Host kernel setting | `sudo sysctl -w vm.max_map_count=262144` |
| Kibana shows no services | No traffic yet, or the agent cannot reach APM Server | `docker compose logs app apm-server`, then `bash scripts/check.sh` |

## Next steps

- Enable security and TLS across the stack
- Add Filebeat to ship the app's logs and correlate them with traces
- Add a second service to show distributed tracing across services
