# elastic-apm-lab

[![ci](https://github.com/konsbour/elastic-apm-lab/actions/workflows/ci.yml/badge.svg)](https://github.com/konsbour/elastic-apm-lab/actions/workflows/ci.yml)

A local lab that runs **Elasticsearch, Kibana and APM Server** with Docker Compose, plus **three microservices in three languages**, each instrumented with its Elastic APM agent:

- **order-service**: Java / Spring Boot, the entry point of a checkout flow
- **inventory-service**: Python / Flask with **PostgreSQL**
- **payment-service**: Node.js / Express

A traffic generator calls the services in a loop, so within a couple of minutes Kibana shows a **service map**, **distributed traces** that cross all three services and the database, latency, throughput and errors.

It is a hands-on way to see how APM agents attach to an application, how the trace context travels between services over HTTP, how data flows through APM Server into Elasticsearch data streams, and what each Kibana view is useful for when investigating an incident.

## Architecture

```mermaid
flowchart LR
    T[traffic<br/>curl loop] -->|HTTP| O[order-service<br/>Java / Spring Boot]
    O -->|GET /stock, POST /reserve| I[inventory-service<br/>Python / Flask]
    O -->|POST /payments| P[payment-service<br/>Node.js / Express]
    I -->|SQL| DB[(PostgreSQL)]
    O -. APM data .-> A[APM Server :8200]
    I -. APM data .-> A
    P -. APM data .-> A
    A -->|bulk index| E[(Elasticsearch :9200)]
    K[Kibana :5601] -->|queries| E
```

| Service | Built from / image | Port | Role |
|---|---|---|---|
| `elasticsearch` | `elasticsearch:${ELASTIC_VERSION}` | 9200 | Single-node cluster that stores the APM data streams |
| `kibana` | `kibana:${ELASTIC_VERSION}` | 5601 | APM / Observability UI |
| `apm-server` | `apm-server:${ELASTIC_VERSION}` | 8200 | Receives agent data and writes it to Elasticsearch |
| `order-service` | [`./app`](app) | 8080 | Spring Boot, Elastic APM **Java** agent attached with `-javaagent` |
| `inventory-service` | [`./inventory-service`](inventory-service) | 5000 | Flask + gunicorn, Elastic APM **Python** agent, queries PostgreSQL |
| `payment-service` | [`./payment-service`](payment-service) | 3000 | Express, Elastic APM **Node.js** agent |
| `postgres` | `postgres:17` | – | Stock table, created from [`db/init.sql`](db/init.sql) |
| `traffic` | `curlimages/curl` | – | Calls the endpoints every ~2 seconds |

All Elastic images use the same version, set once in [`.env`](.env).

### The checkout flow

`GET /api/checkout/{sku}` on order-service:

1. asks **inventory-service** for the stock of the SKU (a PostgreSQL `SELECT`; about 10% of lookups run a slow `pg_sleep(0.5)` query on purpose),
2. charges the order through **payment-service** (a custom `fraud check` span, then a simulated card processor; about 10% of payments fail with `502`),
3. reserves one item in **inventory-service** (a PostgreSQL `UPDATE ... RETURNING`).

`SKU-0000` has no stock, so it returns `409 OUT_OF_STOCK` after step 1.

Each agent reads the W3C `traceparent` header of the incoming request and adds it to outgoing ones, so all of this is **one trace** in Kibana.

## Quick start

**Requirements:** Docker with Compose v2, about 6 GB of RAM for Docker. No Docker locally? Open the repo in **GitHub Codespaces** (Code → Codespaces → Create codespace) and run the same commands there.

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
  [OK]   order-service health is UP
  [OK]   inventory-service health is UP
  [OK]   payment-service health is UP

APM data in Elasticsearch
  [OK]   Trace documents: ...
  [OK]   Error documents: ...
  [OK]   Traces from order-service: ...
  [OK]   Traces from inventory-service: ...
  [OK]   Traces from payment-service: ...
  [OK]   inventory-service transactions inside order-service traces: ...
```

The same check runs in CI: every push starts the full stack on a GitHub Actions runner and waits until `check.sh` passes (see [`ci.yml`](.github/workflows/ci.yml)).

Then open **Kibana → Observability → Applications → Service inventory**: <http://localhost:5601/app/apm/services>.

## What to look at in Kibana

| Where | What you see |
|---|---|
| **Service inventory** | The three services with latency, throughput and failed transaction rate |
| **Service map** | order-service → inventory-service → postgresql, and order-service → payment-service |
| **order-service → Transactions → `GET /api/checkout/{sku}` → Trace sample** | One waterfall across Java, Python, Node.js and SQL spans |
| **inventory-service → Dependencies** | `postgresql`, with the slow `pg_sleep` queries in the latency distribution |
| **payment-service → Errors** | `Card processor timeout (simulated)`; the same failure appears in order-service as a 502 |

order-service also keeps four single-service endpoints:

| Endpoint | Behaviour | Where to look in Kibana |
|---|---|---|
| `GET /api/hello` | Fast response | Throughput, baseline latency |
| `GET /api/slow` | Sleeps 100–1500 ms | Latency distribution, p95 / p99 |
| `GET /api/fail` | Throws an exception ~30% of the time | Errors tab, failed transaction rate |
| `GET /api/orders/{id}` | Wraps a simulated DB call in a custom span (`db / simulated / query`) | Trace waterfall of a single transaction |

## How the agents are attached

| Service | How |
|---|---|
| order-service (Java) | `-javaagent` flag at JVM start, see below |
| inventory-service (Python) | `ElasticAPM(app)` in [`app.py`](inventory-service/app.py) wraps Flask; psycopg2 is instrumented automatically |
| payment-service (Node.js) | `require('elastic-apm-node').start()` as the first line of [`index.js`](payment-service/index.js), before Express is loaded |

All three read their settings from `ELASTIC_APM_*` environment variables in `docker-compose.yml`.

The order-service [`Dockerfile`](app/Dockerfile) is multi-stage:

1. **Build stage:** Maven compiles the Spring Boot jar.
2. **Run stage:** a JRE image downloads the Elastic APM agent jar from Maven Central and starts the app with `java -javaagent:/app/elastic-apm-agent.jar -jar app.jar`, as a non-root user.

The agent reads its configuration from environment variables set in `docker-compose.yml`:

| Variable | Value | Purpose |
|---|---|---|
| `ELASTIC_APM_SERVICE_NAME` | `order-service` | Service name in Kibana |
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

This is a **local lab**: Elasticsearch security is disabled (`xpack.security.enabled=false`) and APM Server accepts data without a secret token, and PostgreSQL uses a fixed lab password, so the setup stays short and readable. A setup beyond a laptop should:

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
- Add Kafka between order-service and a new notification service, to trace asynchronous messaging
