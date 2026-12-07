# 10. Deployment and operations

> **Previous:** [9. Feature workflows](09-feature-workflows.md) · **Next:** [11. Architecture review](11-architecture-review.md)
> **Files:** [`src/docker-compose.yml`](../../src/docker-compose.yml), [`Makefile`](../../Makefile), [`src/monitoring/`](../../src/monitoring), [`src/backup/`](../../src/backup), [`scripts/`](../../scripts), [`.github/workflows/main.yml`](../../.github/workflows/main.yml)

## 10.1 Deployment architecture

Everything runs on **one Docker host** as one Compose project named `collablab`.

```mermaid
---
title: Deployment — containers, host ports and volumes
---
%% id: deployment
flowchart TB
    subgraph host["Docker host (127.0.0.1 only)"]
        direction TB
        p8443(["127.0.0.1:8443 HTTPS"])
        p8081(["127.0.0.1:8081 HTTP → redirect"])
        p3000(["127.0.0.1:3000 HTTP"])
        p8080(["127.0.0.1:8080 HTTP"])
        p5433(["127.0.0.1:5433 PostgreSQL"])
        p9090(["127.0.0.1:9090 HTTP"])
        p3001(["127.0.0.1:3001 HTTP"])
        p3002(["127.0.0.1:3002 HTTP"])
        certs[/"src/certs (bind mount, read-only)"/]

        subgraph net["Compose default network (DNS by service name)"]
            FE["frontend<br/>nginx :80 :443"]
            NE["backend-nestjs :3000"]
            SP["backend-spring :8080"]
            DB["db (postgres:18) :5432"]
            MIG["prisma-migrate (one-shot)"]
            BK["backups"]
            MDI["monitoring-db-init (one-shot)"]
            PE["postgres-exporter :9187"]
            BB["blackbox-exporter :9115"]
            BE["backup-exporter :9100"]
            PR["prometheus :9090"]
            GR["grafana :3000"]
            UK["status-page (Uptime Kuma) :3001"]
        end

        v1[("postgres_data")]
        v2[("avatar_uploads")]
        v3[("collablab_backups (external)")]
        v4[("collablab_prometheus (external)")]
        v5[("collablab_grafana (external)")]
        v6[("collablab_status (external)")]
    end

    p8443 --> FE
    p8081 --> FE
    p3000 --> NE
    p8080 --> SP
    p5433 --> DB
    p9090 --> PR
    p3001 --> GR
    p3002 --> UK
    certs --> FE
    DB --- v1
    NE --- v2
    BK --- v3
    BK -. "read-only" .- v2
    BE -. "read-only" .- v3
    PR --- v4
    GR --- v5
    UK --- v6

    classDef edgec fill:#ECEBF5,stroke:#5B5B7A,color:#24243A
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef datac fill:#FEF0C7,stroke:#B54708,color:#4A2604
    classDef opsc fill:#F2F4F3,stroke:#64776B,color:#22342A
    classDef port fill:#FFFFFF,stroke:#1D5F8C,color:#12324A
    class FE edgec
    class NE,MIG nestc
    class SP springc
    class DB,v1,v2,v3,v4,v5,v6,certs datac
    class BK,MDI,PE,BB,BE,PR,GR,UK opsc
    class p8443,p8081,p3000,p8080,p5433,p9090,p3001,p3002 port
```

Every published port is bound to **`127.0.0.1`**, so nothing is reachable from other machines. **Only `8443` is meant for users.** The others (NestJS, Spring, PostgreSQL, Prometheus, Grafana, Uptime Kuma) are convenience ports for developers and use plain HTTP (see [chapter 11](11-architecture-review.md)).

### Host ports

| Host port | Service | Env variable | Protocol |
| --- | --- | --- | --- |
| 8443 | frontend (Nginx :443) | — | HTTPS / WSS |
| 8081 | frontend (Nginx :80) | — | HTTP → `308` to HTTPS |
| 3000 | backend-nestjs | `NEST_PORT` | HTTP |
| 8080 | backend-spring | `SPRING_PORT` | HTTP / WS |
| 5433 | db | — | PostgreSQL |
| 9090 | prometheus | `PROMETHEUS_PORT` | HTTP |
| 3001 | grafana | `GRAFANA_PORT` | HTTP |
| 3002 | status-page | `STATUS_PORT` | HTTP |

### Volumes

| Volume | Mounted in | Content | Removed by `make db-reset`? |
| --- | --- | --- | --- |
| `postgres_data` | db `/var/lib/postgresql` | Database files | yes |
| `avatar_uploads` (name from `AVATAR_VOLUME`, default `collablab_avatar_uploads`) | nestjs `/app/uploads/avatars`, backups `/avatars:ro` | Avatar images | yes |
| `collablab_backups` (external) | backups `/backups`, backup-exporter `:ro` | Backup sets and the metrics file | no |
| `collablab_prometheus` (external) | prometheus `/prometheus` | 15 days / 1 GB of metrics | no |
| `collablab_grafana` (external) | grafana `/var/lib/grafana` | Grafana state | no |
| `collablab_status` (external) | status-page `/app/data` | Uptime Kuma data | no |

An **external** volume is created by `make up` (`docker volume create`) instead of by Compose. Compose therefore never deletes it, even with `down --volumes`.

## 10.2 Startup order

```mermaid
---
title: Container dependencies (depends_on)
---
%% id: startup-order
flowchart LR
    DB["db<br/>healthy: pg_isready"] --> MIG["prisma-migrate<br/>completed successfully"]
    MIG --> NE["backend-nestjs<br/>healthy: GET /health/database"]
    DB --> NE
    MIG --> BK["backups<br/>healthy: backup.sh health"]
    DB --> BK
    BK -- "started" --> BE["backup-exporter"]
    DB --> MDI["monitoring-db-init<br/>completed"] --> PE["postgres-exporter"]
    SP["backend-spring"]:::free
    FE["frontend"]:::free
    PR["prometheus"]:::free
    GR["grafana"]:::free
    BB["blackbox-exporter"]:::free
    UK["status-page"]:::free

    classDef free fill:#F2F4F3,stroke:#64776B,color:#22342A,stroke-dasharray:4 3
```

Services with a **dashed** border have **no dependency** and start immediately. Spring and Nginx do not wait for NestJS. This is safe:
- Nginx resolves backend names at request time (`resolver 127.0.0.11`), and answers `502` until a backend is up.
- Spring only calls NestJS when a client acts.
- Browsers reconnect by themselves.

`restart: unless-stopped` restarts a container when its process **exits**. Docker does **not** restart a container that is only marked *unhealthy*.

## 10.3 How each image is built

| Image | Build stages | Notes |
| --- | --- | --- |
| frontend | `node:24-alpine` → `npm ci` → `npm run build` with build arg `VITE_API_URL` → `nginx:stable-alpine` with `dist/` and `nginx.conf` | Changing the API URL requires a **rebuild** |
| backend-nestjs | `node:24-alpine` builder (`npm ci`, `prisma generate`, `nest build`) → stage `migrate` (runs `prisma migrate deploy`) → runner (`npm ci --omit=dev`, `dist/`, runs as user `node`) | The same Dockerfile produces both the API image and the migration job |
| backend-spring | `eclipse-temurin:25-jdk-alpine` → `./mvnw verify` (**runs the tests**) → `eclipse-temurin:25-jre-alpine`, runs as user `spring` | A failing test fails the image build |
| backups | `postgres:18` + `backup.sh`, runs as UID 1000 | Uses `pg_dump`, `pg_restore`, `tar`, `sha256sum`, `flock` |

## 10.4 Make commands

| Command | What it does |
| --- | --- |
| `make up` (or `make`) | Creates certificates if missing, creates the external volumes, then `docker compose up -d --build` |
| `make down` / `stop` / `restart` / `ps` / `logs` | Usual Compose actions |
| `make clean` / `fclean` | `down --remove-orphans` (`fclean` also removes local images); **data is kept** |
| `make re` | `clean` + `up` |
| `make certs` | Self-signed certificate for `localhost` / `127.0.0.1` / `::1`, valid 365 days, in `src/certs/` |
| `make migration NAME=x` | Generates a Prisma migration SQL file for review (`--create-only`) |
| `make backup` | Runs one full backup now (`backups once`) |
| `make db-backup` | Database-only archive into `backups/` on the host ([`scripts/db.sh`](../../scripts/db.sh)) |
| `make db-restore BACKUP=… TARGET_DB=…` | Restores an archive into a **new** database (refuses the live database and system databases) |
| `make db-reset CONFIRM_RESET=delete-data` | Deletes database and avatar data; backups and monitoring data are kept |
| `make db-test` | Tests backup and restore in an isolated PostgreSQL ([`tests/database-tools.sh`](../../tests/database-tools.sh)) |
| `make test-e2e` | Creates `collablab_test`, migrates it, runs the NestJS e2e tests |

All Compose commands use `docker compose --env-file src/.env -f src/docker-compose.yml`. Configuration is described in the [configuration reference](../reference/configuration-reference.md).

## 10.5 Monitoring

```mermaid
---
title: Monitoring data flow
---
%% id: monitoring
flowchart LR
    subgraph targets["Application"]
        FE["frontend /healthz"]
        NE["nestjs /health and /health/database"]
        SP["spring /health"]
        DB[("PostgreSQL")]
        BV[("backup.prom file")]
    end
    BB["blackbox-exporter<br/>module http_2xx"] -- "HTTP GET every 30 s" --> FE & NE & SP
    PE["postgres-exporter<br/>user collablab_monitor (pg_monitor)"] --> DB
    BE["backup-exporter<br/>node-exporter textfile"] --> BV
    PR["Prometheus<br/>scrape 30 s · rules · 15 d retention"] --> BB & PE & BE
    PR --> GRm["grafana /metrics"]
    GR["Grafana<br/>dashboard: CollabLab monitoring"] -- "PromQL" --> PR
    PR --> AL["alert rules<br/>(no Alertmanager: visible in Prometheus and Grafana only)"]

    classDef opsc fill:#F2F4F3,stroke:#64776B,color:#22342A
    classDef app fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    class BB,PE,BE,PR,GR,GRm,AL opsc
    class FE,NE,SP,DB,BV app
```

**Prometheus jobs** ([`prometheus.yml`](../../src/monitoring/prometheus/prometheus.yml)): `prometheus`, `grafana`, `blackbox`, `postgres`, `backups`, and `services`. The `services` job probes through Blackbox and labels each target `service="website" | "api" | "realtime" | "database_access"`.

**Alert rules** ([`rules/alerts.yml`](../../src/monitoring/prometheus/rules/alerts.yml), tested by [`tests/monitoring-rules.yml`](../../tests/monitoring-rules.yml)):

| Alert | Condition | For | Severity |
| --- | --- | --- | --- |
| `ServiceUnavailable` | `probe_success{job="services"} == 0` | 2 m | critical |
| `PostgresUnavailable` | `pg_up == 0` | 2 m | critical |
| `MetricsTargetUnavailable` | `up{job!="services"} == 0` | 2 m | warning |
| `BackupMissing` | backup timestamp metric absent | 5 m | warning |
| `BackupStale` | last success older than interval + 1 h | 1 m | critical |
| `BackupMetricsInvalid` | textfile scrape error | 2 m | warning |

**Grafana** is provisioned from files: the datasource ([`datasources/prometheus.yml`](../../src/monitoring/grafana/provisioning/datasources/prometheus.yml)) and the dashboard [`collablab-overview.json`](../../src/monitoring/grafana/dashboards/collablab-overview.json). The dashboard has panels for Website, API, Realtime, Database access, PostgreSQL, backup freshness, completed backup sets, firing alerts, probe response time, PostgreSQL connections and transactions, process memory, and availability history. Login is `admin` with `GRAFANA_ADMIN_PASSWORD`; anonymous access and sign-up are disabled.

**What is not monitored:** application-level metrics such as request rates, error rates, WebSocket sessions and messages per second. Neither backend exposes `/metrics`. There is also no Alertmanager, so alerts do not notify anyone.

**Uptime Kuma** (`status-page`) runs with an empty data volume. Monitors and the public status page must be created by hand in its web UI; nothing is provisioned.

## 10.6 Backups and recovery

```mermaid
---
title: Backup service loop (backup.sh)
---
%% id: backup-loop
flowchart TD
    S([container starts: backup.sh loop]) --> O["run backup.sh once"]
    O --> L{flock on .backup.lock}
    L -- busy --> SK[skip this run]
    L -- acquired --> C["remove old .partial.* folders<br/>create .partial.XXXXXX"]
    C --> D["pg_dump --format=custom → database.dump<br/>pg_restore --list (verify)"]
    D --> A["tar -czf avatars.tar.gz from /avatars<br/>tar -tzf (verify)"]
    A --> H["sha256sum → SHA256SUMS<br/>completed-at, .complete marker"]
    H --> M["rename to collablab-UTCTIME-ID<br/>(atomic: a set is complete or absent)"]
    M --> R["delete the oldest sets beyond BACKUP_KEEP_COUNT (7)"]
    R --> W["write backup.prom<br/>last_success_timestamp, interval, retained_sets"]
    W --> OKs{succeeded?}
    SK --> OKs
    OKs -- yes --> Z["sleep BACKUP_INTERVAL_SECONDS (86400)"]
    OKs -- no --> Y["sleep 300 s and retry"]
    Z --> O
    Y --> O

    classDef opsc fill:#F2F4F3,stroke:#64776B,color:#22342A
    classDef datac fill:#FEF0C7,stroke:#B54708,color:#4A2604
    class S,O,L,SK,C,R,W,OKs,Z,Y opsc
    class D,A,H,M datac
```

| Aspect | Value |
| --- | --- |
| What | The full database (`pg_dump` custom format) and every avatar file |
| When | At container start, then every 24 h (`BACKUP_INTERVAL_SECONDS`); manually with `make backup` |
| Retention | The last 7 complete sets (`BACKUP_KEEP_COUNT`) |
| Where | Docker volume `collablab_backups`, **on the same host** |
| Integrity | Archives are verified before publishing; SHA-256 sums are stored; the folder rename is atomic |
| Health | The container healthcheck `backup.sh health` passes if the last success is newer than interval + 1 h; Prometheus alerts `BackupMissing` / `BackupStale` |
| Restore | `make db-restore BACKUP=<file> TARGET_DB=<new_name>` creates a **new** database from `template0` and restores in one transaction. Switching the app to it, and restoring avatars, are manual steps. |
| Proof | [`tests/backup-service.py`](../../tests/backup-service.py) (CI) creates data, backs it up, restores it into a fresh project and checks the application |

There is no written step-by-step disaster-recovery runbook in the repository yet.

## 10.7 Continuous integration

```mermaid
---
title: GitHub Actions — jobs run on every pull request and push to main
---
%% id: ci-pipeline
flowchart LR
    T(["pull_request / push → main"]) --> J1 & J2 & J3 & J4 & J5
    J1["repository<br/>required files · db scripts syntax<br/>compose config · docker compose build<br/>(Spring tests run here) · promtool check"]
    J2["database<br/>tests/database-tools.sh<br/>tests/backup-service.py"]
    J3["monitoring<br/>tests/monitoring.py<br/>(isolated Docker project)"]
    J4["frontend<br/>npm ci · eslint · vite build"]
    J5["nestjs<br/>vitest unit · prisma migrate deploy<br/>SQL constraint tests · e2e tests · oxlint · nest build<br/>(PostgreSQL service container)"]

    classDef opsc fill:#F2F4F3,stroke:#64776B,color:#22342A
    class T,J1,J2,J3,J4,J5 opsc
```

The five jobs run **in parallel**. A new push to the same pull request cancels the previous run (`concurrency.cancel-in-progress`). There is no deployment job: CollabLab is only run locally.

## 10.8 Local development

The README documents only the Docker workflow and the test commands. The configuration also allows a faster frontend loop, but **this setup is inferred from the configuration and was not tested** while writing this document:

| Part | How | Why it works |
| --- | --- | --- |
| Backends | `make up` (the full stack) | — |
| Frontend | `cd src/frontend && VITE_API_URL=https://localhost:8443/api npm run dev` → `http://localhost:5173` | NestJS CORS and Spring's WebSocket origins both allow `http://localhost:5173`. Both ports are on `localhost`, so they count as the **same site**, and the `SameSite=Lax` cookie is sent. Accept the self-signed certificate at `https://localhost:8443` first. |

Pointing `VITE_API_URL` directly at NestJS (`http://localhost:3000`) does **not** work for live features. Both socket helpers build the WebSocket address from the API address (`…/api` → `…/ws`, or the API origin + `/ws`), so they assume NestJS and Spring share **one origin**, which only Nginx provides.

Backend unit tests run without Docker: `npm test` in `src/backend/nestJS`, `./mvnw test` in `src/backend/spring-realtime`.
