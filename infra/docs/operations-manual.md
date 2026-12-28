# Operations manual

Day-two operation of the Hestia service on its VM: monitoring, updates and rollback, backup and
restore, key rotation, typical failures and the intake export. The VM is set up as described in the
[setup guide](setup-guide.md). Placeholders: `<APP_HOST>` is the VM's host name, `<deploy-path>` is
`/opt/hestia/app`. All `docker compose` commands run in `<deploy-path>`:

```bash
cd /opt/hestia/app
alias hc='sudo docker compose -f compose.prod.yaml --env-file .env'
```

## 1. Containers at a glance

| Container | Role | Health |
| --- | --- | --- |
| `hestia-traefik` | TLS, routing (started from `infra/traefik/compose.yaml`, separate compose project) | none; check the certificate |
| `hestia-server` | the one Spring Boot server | Docker healthcheck on `/actuator/health/readiness`, management port 8081 (includes the database) |
| `hestia-postgres` | database `hestia` | `pg_isready` |
| `hestia-learninggoalhub-web`, `hestia-workshopper-web`, `hestia-examlense-web` | nginx per client | `hestia-learninggoalhub-web` has a healthcheck, the others depend on the server being healthy |
| `hestia-backup` | daily `pg_dump` | log line per dump |

Docker restarts all of them after a crash or a VM reboot (`restart: unless-stopped`). Traefik is not
part of the application compose file, so after a rebuilt VM start it with the setup guide's step 4.

## 2. Monitoring

### Health

On the VM:

```bash
hc ps
sudo docker inspect -f '{{.State.Health.Status}}' hestia-server hestia-postgres
sudo docker exec hestia-server curl -fsS http://localhost:8081/actuator/health
sudo docker exec hestia-server curl -fsS http://localhost:8081/actuator/health/liveness
sudo docker exec hestia-server curl -fsS http://localhost:8081/actuator/health/readiness   # incl. database
```

The actuator runs on its own **management port 8081** (`MANAGEMENT_SERVER_PORT`), apart from the
application port 8080. No nginx or Traefik routes to 8081 (the clients' nginx proxies only `/api/`,
`/core/api/` and the SAML paths to 8080); do not add a route. Health on 8081 answers without login
and without details (`UP`/`DOWN` only). On 8080 the actuator offers nothing but health in local runs;
every other actuator path is refused there.

### Metrics (Prometheus)

`/actuator/prometheus` on port 8081 serves the server's metrics in Prometheus format, among them:

| Metric | What |
| --- | --- |
| `http_server_requests_seconds_count` / `_sum` / `_bucket` | request rate, error rate (label `status`, `outcome`) and latency (buckets 50 ms … 30 s) per method and URI template |
| `jvm_memory_used_bytes`, `jvm_gc_pause_seconds`, `jvm_threads_live_threads`, `process_cpu_usage` | JVM |
| `hikaricp_connections_*` | database connection pool |
| `hestia_backup_last_success_timestamp_seconds` | time of the last complete backup (Unix seconds; 0 = none recorded) |

The endpoint needs the bearer token `HESTIA_METRICS_TOKEN` from `.env`; without a token set it
answers 401. Query it on the VM:

```bash
sudo docker exec hestia-server sh -c 'curl -fsS -H "Authorization: Bearer $HESTIA_METRICS_TOKEN"   http://localhost:8081/actuator/prometheus' | head -n 40
```

**Central monitoring (pull).** The central Prometheus of the ITG scrapes the endpoint every 15 s.
The compose file publishes port 8081 on the host only at `METRICS_BIND` (default `127.0.0.1`, so
only the VM itself reaches it). To let the monitoring scrape:

1. Generate a token (`openssl rand -hex 32`), set it as `HESTIA_METRICS_TOKEN` and set
   `METRICS_BIND` to the VM's address the monitoring reaches (both as variables/secrets of the
   GitHub environment, which the deploy writes into `.env`), then redeploy.
2. Ask the ITG to scrape `http://<VM address>:8081/actuator/prometheus` with
   `Authorization: Bearer <token>` and to limit the firewall on 8081 to the address of the central
   monitoring (ITG). Hand over the token outside the repository.

Every Grafana user of the AET sees these metrics, so labels must not carry personal data or
secrets. The request metrics use the URI *template* (`/learninggoalhub/api/courses/{courseId}`,
never the raw path with IDs); requests that no controller handles are counted as `UNKNOWN` or
`NOT_FOUND`. The model clients add no URI labels. Check a new metric's labels before adding it.

**Alerts to request from the ITG** (PromQL; adjust the job selector to the ITG's scrape config):

```promql
# Backup older than 26 hours (or none recorded)
time() - hestia_backup_last_success_timestamp_seconds > 26 * 3600

# More than 5 % server errors (5xx) over 10 minutes
(
  sum(rate(http_server_requests_seconds_count{status=~"5.."}[10m]))
  /
  sum(rate(http_server_requests_seconds_count[10m]))
) > 0.05
```

Give the second one `for: 10m`, so a short burst does not page.

### External check

The server answers without login on `GET /examlense/api/healthz` (through Traefik and nginx), which
also proves that TLS, routing and the server work. Point an external monitor (uptime service or a
cron job on another machine) at it, every minute or two, and alert on anything but HTTP 200:

```bash
curl -fsS -o /dev/null -w '%{http_code}\n' https://<APP_HOST>/examlense/api/healthz
curl -fsS -o /dev/null -w '%{http_code}\n' https://<APP_HOST>/workshopper/api/workshop/health
```

Also alert on the certificate's remaining validity (alert below 14 days):

```bash
echo | openssl s_client -connect <APP_HOST>:443 -servername <APP_HOST> 2>/dev/null | openssl x509 -noout -enddate
```

A login test needs a real identity-provider account and is manual: open
`https://<APP_HOST>/learninggoalhub/` and check that you are sent to the identity provider.

### Logs

```bash
sudo docker logs --tail 200 -f hestia-server        # application, Flyway, SAML
sudo docker logs --tail 100 hestia-postgres
sudo docker logs --tail 100 hestia-traefik          # routing, certificate problems
sudo docker logs --tail 20  hestia-backup           # one "backup written" line per day
```

The server logs one JSON object per line in the Elastic Common Schema (ECS) on Staging and
Production (`@timestamp`, `log.level`, `log.logger`, `message`, `service.name`,
`service.environment`, `error.*` with the stack trace); local runs keep the readable format.
Read them with `jq`, e.g. only warnings and errors:

```bash
sudo docker logs --since 1h hestia-server 2>&1 | jq -Rr 'fromjson? | select(.log.level == "WARN" or .log.level == "ERROR") | "\(."@timestamp") \(.log.level) \(.message)"'
```

Container logs go to journald (setup guide, step 2), which deletes entries older than 90 days.
The logs hold IP addresses (nginx, server), so this limit is the one the privacy policy states; do
not raise it without changing the policy. `docker logs` keeps working with the journald driver.
Older entries: `sudo journalctl CONTAINER_NAME=hestia-server --since "2 days ago"`.

### What to watch

- Disk: `df -h /` and `sudo docker system df`. Postgres volume, file storage, images and backups
  share the disk. Remove unused images after updates: `sudo docker image prune -f`.
- Memory: the server is capped at 2500 MB (`mem_limit`), the heap at 70 % of that. Repeated
  `OOMKilled` (`sudo docker inspect -f '{{.State.OOMKilled}}' hestia-server`) means the cap or the
  VM is too small.
- Backups: the newest file in `/opt/hestia/backups/hestia` must be less than 26 hours old
  (see section 4).
- Certificate and Traefik: see above.
- The security note of the server image: it starts the JVM with `-XX:-UseBASE64Intrinsics`
  (workaround for CVE-2026-114938 until the base image is Java 21.0.13.1 or later). The smoke test
  checks the flag after every deploy. Remove the flag only after `java -version` in the running
  image shows a fixed release.

### Inactivity deletion

Every night at 03:30 (server time) the server warns accounts without a login for 300 and 350 days
and deletes those without one for 365 days (`server/docs/privacy.md`). Two GitHub environment
variables control it; the deploy writes them into `.env`:

| Variable | Default | Effect |
| --- | --- | --- |
| `HESTIA_INACTIVITY_ENABLED` | `true` | `false` stops the nightly run (kill switch) |
| `HESTIA_INACTIVITY_DRY_RUN` | `false` | `false` deletes (default of the deployments since 2026-11-30); `true` only logs what it would warn and delete |

Warnings are shown only at the next login; there is no mail. Each run logs one
line `Inactivity sweep …` with its counts: `sudo docker logs hestia-server | grep -i 'inactivity\|dry run'`.
A change takes effect after the next deploy, or at once with `hc up -d hestia-server` after editing
`.env` on the VM (the next deploy overwrites `.env` again).

## 3. Updates and rollback

### How a deploy works

Every run of "hestia CI/CD" goes through the same pipeline: tests and, at the same time, the build of
four images; then image scan, copy of the role script, deploy, smoke test. The deploy waits for all
tests and scans, so a failed one stops it. The images of a run with a failed test are in GHCR all the
same: a tag there is no proof of green tests. The deploy writes `.env` (with `IMAGE_TAG=<tag>`), runs
`docker compose pull` and `up -d`; only containers whose image changed are recreated, Postgres and
its volume stay. Flyway applies new migrations when the server starts.

There are two environments with two paths:

- **Staging** gets every push to `main`, with images tagged `sha-<full commit hash>`.
- **Production** only gets published releases, with images tagged `vX.Y.Z`. Every Production deploy
  is a release; there is no Production deploy of an untagged commit.

### Release process

The steps are in "Releases" in `CONTRIBUTING.md`. In short:

1. release-please keeps a release pull request open on `main`. Merging it creates the tag `vX.Y.Z`
   and a draft GitHub release.
2. The maintainer checks the release on Staging, completes the release notes and publishes the
   draft.
3. Publishing starts "hestia CI/CD" and "landing-page CI/CD" for the tag. Both deploy jobs wait for
   the required reviewer of the `Production` environment; after the approval they deploy and run
   the smoke test.

A manual run with environment Production is accepted only for a published release: the job
`release-gate` fails within seconds when `image-tag` is not a release tag `vX.Y.Z` (empty or
`sha-…`), when the run does not use that same tag as its ref ("Use workflow from"), or when the tag
has no published release.

### Update

Staging: merge a pull request into `main`; CI deploys. Production: publish a release (above). To
redeploy without a code change, for example after changing a secret, run the workflow by hand:

```bash
# Staging, current main
gh workflow run "hestia CI/CD" --ref main
# Production, the release that is running now (see the tag in hestia-server's image)
gh workflow run "hestia CI/CD" --ref vX.Y.Z -f environment=Production -f image-tag=vX.Y.Z
gh run watch
```

Check afterwards: the run is green including the smoke test, and `sudo docker inspect -f
'{{.Config.Image}}' hestia-server` shows the expected tag (`sha-…` on Staging, `vX.Y.Z` on
Production).

Base images are pinned by digest (`server/Dockerfile`, `infra/compose.prod.yaml`,
`infra/traefik/compose.yaml`); Dependabot proposes new digests weekly as pull requests. After such
a change is merged, pull and recreate on purpose: `hc pull && hc up -d` for the application, and for Traefik
`cd /opt/hestia/traefik && sudo docker compose pull && sudo docker compose up -d`. A new Postgres
minor version is a drop-in replacement, a new major version is not (do a dump and restore).

### Upgrade notes

Changes an operator has to know about when updating; the newest first.

- **Upload limit raised from 10 MB to 50 MB** (ExamLense model solutions and grading against them).
  ExamLense's exams and model solutions and Workshopper's slide templates now accept files up to
  `HESTIA_UPLOAD_MAX_FILE_SIZE` (default `50MB`; before: 10 MB for exams, 30 MB through
  Workshopper's proxy for templates). The ExamLense and Workshopper clients' nginx allow 60 MB
  requests. To keep the old limit set `HESTIA_UPLOAD_MAX_FILE_SIZE=10MB`; to go above about 55 MB
  raise `client_max_body_size` in the client's `nginx.conf` too, and above 100 MB the server's
  multipart limit (`SPRING_SERVLET_MULTIPART_MAX_FILE_SIZE`), or the server does not start.
  Materials is unchanged (up to 100 MB per file).

### Image scan and SBOMs

After the build, CI scans every image with Trivy (`.github/workflows/image-scan.yml`, job
`scan-images` in "hestia CI/CD", job `scan` in "landing-page CI/CD"), also in pull requests. The
scan

- fails on a CRITICAL vulnerability for which a fixed version exists; the deploy then does not run,
- lists all HIGH and CRITICAL findings, fixed or not, in the run's summary page (section "Trivy:
  <image>") and in the job log, without failing,
- writes a CycloneDX SBOM of the image (`hestia-<image>.cdx.json`), kept as a run artifact
  `sbom-<image>` for 30 days.

A published GitHub release gets the SBOMs of all five images (server, three clients, landing site)
as release assets; the jobs `release-sboms` and `release-sbom` upload them.

The scan only sees vulnerabilities known at build time. To check a running image again, re-run
the scan job of its run or scan by hand: `trivy image ghcr.io/ls1intum/hestia/server:<tag>`.

When the scan is red:

1. Open the failed job; the last step lists the CRITICAL findings with package, installed and
   fixed version.
2. Fix it in a pull request: a new base image digest (Dockerfile; wait for or trigger the weekly
   dependency update), a dependency bump (`build.gradle.kts`, `package.json`/`package-lock.json`),
   or for an OS package a newer base image. Merge; the pipeline scans again and deploys.
3. Only if the finding does not apply (code path not used, package only in a build stage) or no
   usable fix exists yet: add the ID to `.trivyignore` with a comment (why, who, review date) in a
   reviewed pull request. Remove the line once the fix is available.

A red scan on a release blocks its Production deploy and its SBOMs; fix on `main` and publish a new
release.

### Rollback

**Production** goes back to the previous release. Find its tag with `gh release list`, then run the
pipeline from that tag with the same tag as image tag:

```bash
gh workflow run "hestia CI/CD" --ref vX.Y.Z -f environment=Production -f image-tag=vX.Y.Z
gh run watch
```

`environment=Production` is required: without it the run deploys to Staging (the default). Running
from the tag (`--ref`) means the run tests and deploys that release's code and configuration, not
`main`'s. The deploy waits for the Production reviewer like a release does. The run scans the old
image again, so a critical vulnerability found since that release blocks the rollback too; then fix
forward with a new release. If the landing page needs it too, run "landing-page CI/CD" the same way.

**Staging** can go back to any earlier `main` commit:

```bash
gh workflow run "hestia CI/CD" --ref main -f image-tag=sha-<good-commit-hash>
```

Check first that the "hestia CI/CD" run of that commit is green: images are also published when a test
fails, and the rollback run tests the current `main`, not the old commit.

```bash
gh run list --workflow "hestia CI/CD" --commit <good-commit-hash>
```

The `image-tag` input must be an existing tag of the server image in GHCR. The tag is written into
`.env` as `IMAGE_TAG` and applies to the server and all three clients.

By hand on the VM, only when CI is unavailable: set `IMAGE_TAG` in `.env` to the previous release tag
(Production) or `sha-<good-commit-hash>` (Staging) and run `hc pull && hc up -d`. The next CI deploy
overwrites `.env` again. Afterwards run the pipeline as above, so that the deployed state is a
release again.

**A rollback restores code, not the database.** A Flyway migration that already ran stays applied.
The older server may refuse to start on a newer schema, or run on it incorrectly. If a migration is
the problem, either ship a new forward migration that undoes it (never edit an applied migration:
Flyway validates checksums and the server refuses to start on a mismatch) or restore a backup taken
before the update (section 4).

**A restore from a dump loses data.** Everything written after the dump was taken is gone: new
accounts, courses, submissions, uploads, changes and deletions. Prefer a forward migration
whenever the data since the update matters, and tell the affected users which time span they lose
before you restore. Before an update that contains a migration, take a fresh dump, so that this span
is as short as possible:

```bash
sudo docker exec hestia-postgres sh -c 'pg_dump -U postgres -Fc hestia' \
  > /opt/hestia/backups/hestia/before-update-$(date +%Y%m%d-%H%M%S).dump
```

(The backup container's pruning only deletes files named `hestia-*.dump`, so this dump stays until
you remove it.)

## 4. Backup and restore

### What is backed up

`hestia-backup` runs once a day at `BACKUP_AT` (default `01:00`, time zone `BACKUP_TZ`, default
`Europe/Berlin`) and writes into `/opt/hestia/backups/hestia` (`BACKUP_DIR`):

- `hestia-<YYYYMMDD-HHMMSS>.dump`: a custom-format `pg_dump` of the whole database `hestia`. The
  database holds all module data **including the material intake files** (stored as bytes in
  `materials.intake_file`).
- `hestia-storage-<YYYYMMDD-HHMMSS>.tar`: a tar of the named volume `storage` (mounted at
  `/app/data` in the server), which holds the files that ExamLense stores (uploaded exams and their
  figures). Uncompressed on purpose: the files are mostly PDFs, and a deduplicating off-VM copy
  stores unchanged files only once.
- `last-success`: the time of the last complete run.

Both files of a run are written under a temporary name and renamed only when both succeeded. After
a complete run, files older than `BACKUP_KEEP_DAYS` (default 13) are deleted; a failed run leaves no
new file, logs `backup FAILED` and never deletes older backups. On its first start, or when the
last success is older than 26 hours, the container backs up right away instead of waiting for
`BACKUP_AT`. The container turns `unhealthy` when `last-success` is older than 26 hours.

Run one backup by hand (for example before a risky change, or to test):

```bash
sudo docker exec hestia-backup sh /tmp/backup.sh
```

**Off the VM:** the local backups live on the same VM as the database. They protect against a bad
migration, a deleted volume or a destructive request, not against losing the VM. Have
`/opt/hestia/backups` copied to another system on a schedule (the service VM operator's backup
system, or `rsync` to another host), after `BACKUP_AT` so that the copy sees complete files, and
keep that copy encrypted and under access control: the backups contain personal data. Copy only
this directory, not the live Postgres data directory.

**Deletion and retention:** a deletion in the application is not removed from existing backups.
Material deleted today is gone from the local backups after `BACKUP_KEEP_DAYS` and from the off-VM
copy after its retention. State the sum of both as the upper bound in the privacy policy, and after
any restore repeat the deletions made since the backup was taken.

Check that backups are running:

```bash
ls -lh /opt/hestia/backups/hestia | tail -5
cat /opt/hestia/backups/hestia/last-success
sudo docker inspect -f '{{.State.Health.Status}}' hestia-backup
sudo docker logs --tail 5 hestia-backup
```

### Restore into the running database

Use this when the data is damaged and you accept losing everything since the dump: **all data
written after the dump was taken is lost** and cannot be recovered from this backup. It runs as the
`postgres` superuser and keeps the original owners and grants (`hestia_owner`, `hestia_app`), which
Flyway and the application need, so do **not** add `--no-owner`.

```bash
hc stop hestia-server
sudo docker exec -i hestia-postgres pg_restore -U postgres -d hestia --clean --if-exists \
  < /opt/hestia/backups/hestia/hestia-<timestamp>.dump
hc start hestia-server
sudo docker logs --tail 50 hestia-server
```

`--clean --if-exists` drops and recreates each object in the dump, so tables and the Flyway history
return to the dump's state; objects created after the dump stay behind. A dump from before a
migration makes the server run that migration again at the next start, which is the intended
behaviour. Warnings about roles or missing objects on a clean database are expected, errors that stop
the restore are not.

### Restore into an empty database (new VM, lost volume)

1. Set up the VM until step 4 of the setup guide and deploy once, so that `hestia-postgres` is
   running with its roles (the deploy creates them on the empty data directory). Stop the server:
   `hc stop hestia-server`.
2. Copy the dump to the VM and restore it as above (`--clean --if-exists` also works on a fresh
   database).
3. Start the server and check the health endpoint.

To start from a completely empty database again: `hc down`, remove the volume
(`sudo docker volume rm app_postgres-data`, check the name with `docker volume ls`), then `hc up -d`.
The role script runs again on the empty data directory. This **deletes all data**; take a dump first.

### Restore the file volume

The tar holds the whole volume and belongs to the dump of the same run. Stop the server, unpack
into the volume, start it again (the volume name is `<compose project>_storage`, check with
`sudo docker volume ls`):

```bash
hc stop hestia-server
sudo docker run --rm -v app_storage:/data -v /opt/hestia/backups/hestia:/in:ro alpine \
  sh -c 'find /data -mindepth 1 -delete && tar xf /in/hestia-storage-<timestamp>.tar -C /data'
hc start hestia-server
```

### Restore drill

A dump that was never restored is not yet a backup. Do the drill once after setup, after every
migration that rewrites data, and at least once a quarter. It restores the newest dump into a
disposable Postgres container and leaves the live database untouched.

```bash
dump=$(ls -t /opt/hestia/backups/hestia/hestia-*.dump | head -1)
echo "drill with $dump"

sudo docker run -d --name hestia-drill -e POSTGRES_PASSWORD=drill -e POSTGRES_DB=hestia postgres:16
until sudo docker exec hestia-drill pg_isready -U postgres -d hestia >/dev/null 2>&1; do sleep 1; done

# Roles the dump refers to (owners and grants), without the real passwords.
sudo docker exec hestia-drill psql -U postgres -c "create role hestia_owner login; create role hestia_app login;"

sudo docker exec -i hestia-drill pg_restore -U postgres -d hestia --exit-on-error < "$dump"

# Evidence: Flyway state and row counts per schema.
sudo docker exec hestia-drill psql -U postgres -d hestia -c \
  "select max(version::int) as latest_migration, count(*) as applied from flyway_schema_history where success;"
sudo docker exec hestia-drill psql -U postgres -d hestia -c \
  "select schemaname, relname, n_live_tup from pg_stat_user_tables order by 1, 2;"

sudo docker rm -f hestia-drill
```

The drill passes when `pg_restore` ends without error, `latest_migration` equals the one in the live
database (`sudo docker exec hestia-postgres psql -U postgres -d hestia -c "select max(version::int)
from flyway_schema_history where success;"`), and the row counts are plausible (`n_live_tup` is
approximate right after a restore; run `analyze` first for exact estimates, or `select count(*)` on a
table you care about). Write the date and result into the operator's log.

## 5. Key rotation

Rotate on a schedule (the SAML certificate before it expires, keys at least yearly) and immediately
when a key may have leaked. General rule: the GitHub environment is the source of truth for every
value in `.env`. Change the secret there, then redeploy so the deploy rewrites `.env` and recreates
the containers: `gh workflow run "hestia CI/CD" --ref main` for Staging, and for Production the
running release again (`gh workflow run "hestia CI/CD" --ref vX.Y.Z -f environment=Production -f
image-tag=vX.Y.Z`, section 3). A change made only in `.env` on the VM is lost at the next deploy.

### SAML keys

The server signs requests and decrypts assertions with
`/opt/hestia/secrets/saml/private-key.pem` and `certificate.crt` (one pair, no second key during a
changeover), so logins break between the swap and the identity provider accepting the new
certificate. Plan a short window.

1. Generate a new pair next to the old one (`new-private-key.pem`, `new-certificate.crt`, command in
   the setup guide, step 6).
2. Send the new certificate to the identity provider operator and agree on the switch time.
3. At that time: move the old pair to a backup name outside `/opt/hestia/secrets/saml`, put the new
   files in under the two fixed names, mode 600 for the key, and restart:
   `hc restart hestia-server`.
4. Test a login with a real account. If it fails, put the old pair back and restart.
5. Securely delete the old key after the identity provider dropped the old certificate.

Changing the identity provider itself (`SAML_IDP_ENTITY_ID`, `SAML_IDP_METADATA_URI`) is a variable
change plus redeploy; the server reads the provider's metadata at startup.

With the federation on (`HESTIA_FEDERATION_ENABLED`), the same certificate is registered in the
federation's metadata administration too: enter the new certificate there as well (alongside the
old one until the switch) and wait until the federation has published new metadata before
swapping the key.

How logins behave, for operating the server:

- **One instance only.** The SAML requests in flight (between the redirect to the identity
  provider and its answer) are kept in the server's memory, not in the database. Run exactly one
  `hestia-server`; with several instances behind a load balancer, logins fail unless the balancer
  keeps each browser on one instance. A restart cancels the logins in flight; users simply log in
  again.
- **Only logins this server started.** Every answer must belong to a request this server sent to
  the same browser (cookie `HESTIA_SAML_NONCE`, path only the login endpoint, `SameSite=None`,
  `Secure`); a login started later in the same browser replaces it, so only the newest of two
  parallel logins finishes. Logins started at the identity provider (IdP-initiated, unsolicited) are rejected,
  also for TUM; links into Hestia go to `/saml2/discovery` or `/saml2/authenticate/tum`.
- **Platform admins** (`HESTIA_PLATFORM_ADMINS`) count only through the TUM login, and an entry
  `user@scope` only when the login's organisation is that scope. A login through another
  university is never an admin.
- **Federation logins** need a scoped `eduPersonPrincipalName` (or `subject-id`) within the
  identity provider's scopes; the NameID alone is refused.
- **Expired federation metadata** is dropped: when no refresh succeeded before the aggregate's
  `validUntil`, the server logs an error ("expired ... without a valid refresh") and offers only the
  TUM login until a reload succeeds.

### Logos key

1. Create a new key in the Logos gateway (or ask its operator), keep the old one valid.
2. Set the GitHub secret `HESTIA_LOGOS_API_KEY` to the new value and redeploy.
3. Check the server log for model calls without authorization errors, then revoke the old key.

The ExamLense provider keys (`EXAMLENSE_OPENAI_API_KEY`, `EXAMLENSE_ANTHROPIC_API_KEY`,
`EXAMLENSE_GEMINI_API_KEY`) rotate the same way. They are repository secrets and so reach every
environment, but the server only receives them where the GitHub environment sets the variable
`HESTIA_EXTERNAL_MODELS` (any non-empty value, e.g. `true`). Staging sets it; Production does not,
so ExamLense calls no provider outside TUM there until the external models run through Logos. The
variable `HESTIA_AI_LOGOS_ROUTES` (`server/docs/ai.md`) sends GPT and Claude through Logos instead;
it needs no provider key and does not depend on `HESTIA_EXTERNAL_MODELS`, so set it on Production
only once the contract for those models is settled. Consent is required either way.

### Database passwords

The role script only runs on an empty data directory, so changing a password in `.env` does not
change the role in Postgres. For each of the three roles (`postgres` = `HESTIA_POSTGRES_PASSWORD`,
`hestia_owner` = `HESTIA_OWNER_PASSWORD`, `hestia_app` = `HESTIA_APP_PASSWORD`), change the role and
the secret together, one role at a time, with a fresh backup first:

```bash
# 1. New value (kept in a shell variable, not in the shell history).
read -rs NEW
# 2. Change the role in the running database; psql substitutes :'pw' when the statement comes on stdin.
printf '%s\n' "alter role hestia_app password :'pw';" \
  | sudo docker exec -i hestia-postgres psql -U postgres -v pw="$NEW"
```

3. Immediately set the same value as the GitHub secret and redeploy. The server (for
   `hestia_app`, `hestia_owner`) and the backup container (for `postgres`) are recreated with the
   new value. Between steps 2 and 3 new database connections with the old value fail, so keep the
   gap short; the running server keeps its open connections until the redeploy.
4. Check `sudo docker inspect -f '{{.State.Health.Status}}' hestia-server` and that
   `hestia-backup` writes a dump (`sudo docker logs --tail 5 hestia-backup`).

### Deploy key (`VM_SSH_PRIVATE_KEY`)

1. `ssh-keygen -t ed25519 -f hestia-deploy-new -C hestia-ci -N ""` on a trusted machine.
2. Append `hestia-deploy-new.pub` to `~<deploy-user>/.ssh/authorized_keys` on the VM (keep the old
   line for now).
3. Replace the GitHub secret `VM_SSH_PRIVATE_KEY` with the new private key and delete the local
   copy.
4. Run a deploy (Staging: `gh workflow run "hestia CI/CD" --ref main`; Production: redeploy the
   running release, section 3). It must be green, including the smoke test, which also logs in over
   SSH.
5. Remove the old public key line from `authorized_keys`.

The gateway keys (`DEPLOYMENT_GATEWAY_*`) belong to the chair's organisation-level configuration;
their owner rotates them. If the VM is reached directly, there are no gateway keys.

### `FILES_SIGNING_SECRET` (`EXAMLENSE_FILES_SIGNING_SECRET`)

1. `openssl rand -hex 32`, set it as the GitHub secret, redeploy.
2. Effect: file URLs issued before the change stop working (HTTP 403). Open pages show broken
   images until they reload; the URLs are created again on every page load, so no data is lost.
   Rotate outside working hours.

### GHCR access

If the packages are private, the VM needs a registry login: `sudo docker login ghcr.io` with a token
that has `read:packages`. Rotate the token by logging in again with the new one; `docker pull` fails
with `denied` or `unauthorized` when it expired.

## 6. Typical failures

| Symptom | Cause and fix |
| --- | --- |
| Test or image-build job red with `429 Too Many Requests` or "Could not resolve all artifacts" (Gradle) | Maven Central rate-limits the shared runners. `gradle.properties` already retries downloads six times with growing pauses; re-run the failed jobs (`gh run rerun <id> --failed`). A deploy only happens from a green run, so nothing is half-deployed. If it persists for hours, a Maven mirror or a build cache in the shared build workflow is the real fix. |
| Browser or `curl` reports the certificate as revoked or expired although `rbg-cert` renewed it | Traefik serves the old file: it only watches its config, not the certificates behind the `live/` symlinks. Check that the hook exists and is executable (`ls -l /usr/local/cert.d/50-restart-traefik`), then `sudo rbg-cert --reinstall` (runs the hook) or `sudo docker restart hestia-traefik`. If `rbg-cert` itself has no valid certificate: `sudo rbg-cert --force-request`, wait about five minutes, `sudo rbg-cert`. |
| Deploy fails with `cp: 'compose.prod.yaml' and 'compose.prod.yaml' are the same file` | The compose file sits at the repository root, where the deploy reusable copies it first. It must stay in `infra/` and the workflow's `docker-compose-file` must name that path. `scripts/deploy-preflight.sh` (job `deploy-preflight`, a required check) catches it in a pull request. |
| Deploy succeeds but Postgres has no roles, or the compose bind mount `./infra/postgres/init` fails | The files landed in a different deploy folder than the one the compose file runs from. The folder is `/opt/hestia/app` in `DEPLOY_PATH` and `deployment-base-path` of the workflow and must exist and belong to the deploy user (setup guide, steps 3 and 8). The role script only runs on an empty data directory: for a database that already holds data nothing needs repairing. |
| `hestia-server` unhealthy or restarting right after a deploy | `sudo docker logs --tail 100 hestia-server`. Usual causes: SAML key files missing or unreadable (`Private key location ... does not exist`), a failed or checksum-mismatching Flyway migration, a missing required variable, the database unreachable, the identity provider's metadata URL unreachable. |
| Deploy fails writing `.env`, or compose says `set X in .env` | A value the compose file requires has no GitHub secret or variable (names in setup guide, step 7). |
| Server refuses to start with "development login must not run" | `ENVIRONMENT=Production` together with the `local` profile, or `SPRING_PROFILES_ACTIVE` overridden. Remove the override. |
| Every login ends in an error at the identity provider | The certificate or metadata registered there no longer matches (key rotation unfinished) or the entity ID changed with `APP_HOST`. Compare the metadata at `https://<APP_HOST>/<prefix>/saml2/service-provider-metadata/tum` with what the provider holds. |
| SPA loads but API calls answer 401 | No session: the browser should have been sent to `/saml2/discovery` (and from there to the identity provider). Check the identity provider settings and the server log. |
| A university is missing on `/saml2/discovery`, or the page shows only the first button | With `HESTIA_FEDERATION_ENABLED=true`: `sudo docker logs hestia-server \| grep -i federation`. "loaded ... N identity providers" is fine; "rejected or unreachable" means the VM cannot reach `HESTIA_FEDERATION_METADATA_URL` or the signature did not verify (new DFN signing certificate: replace `server/src/main/resources/federation/dfn-aai.pem` after checking its fingerprint on the DFN pages, release a new image). |
| A user of another university gets "Login rejected" | `sudo docker logs hestia-server \| grep "SAML login rejected"`. "may not assert the organisation" means the identity provider sent a `schacHomeOrganization` or `eduPersonPrincipalName` outside its scopes in the federation metadata; that is for its operator to fix. A missing organisation means it released neither attribute; "no scoped user id" that it released no `eduPersonPrincipalName`/`subject-id`. "answers no authentication request" means the login was started at the identity provider, took longer than 15 minutes, or the browser dropped the cookie `HESTIA_SAML_NONCE` (plain HTTP instead of HTTPS, or a restart in between); start again from `/saml2/discovery`. |
| After a restart all file links of ExamLense are broken | The signing key changed or was not persistent. `EXAMLENSE_FILES_SIGNING_SECRET` is required; the compose file refuses to start without it, so a hand-made `.env` is incomplete. |
| Job `scan-images` red | A CRITICAL vulnerability with a fixed version in an image; see "Image scan and SBOMs" (section 3). |
| `pull` says `denied` or `unauthorized` | GHCR login expired; see "GHCR access". |
| Smoke test fails on `UseBASE64Intrinsics` | The server started without `-XX:-UseBASE64Intrinsics` (entrypoint changed). See the security note in section 2. |
| Disk full | `df -h`, `sudo docker system df`. Prune images (`sudo docker image prune -f`), move old dumps off the VM. Never delete the Postgres volume. |
| Large uploads fail with a 502 after about a minute | Traefik's read timeout. `infra/traefik/compose.yaml` raises it to 600 s on `websecure`; a proxy started from an older copy of that file needs the setting. |
| Traefik answers 404 for a client | The client container is not on `hestia-edge`, or `APP_HOST` does not match the requested host. `sudo docker network inspect hestia-edge` lists the attached containers. |

## 7. Intake export

Uploaded course material from the intake page (`/start`) is stored in the database. There is
deliberately no admin web page to read it: only someone with shell access to the VM can export it.
`infra/scripts/export-intake.sh` writes one folder per submission with its files and a
`submission.json` (who submitted it, which terms version and hash, which consents, when, and the
files with size and SHA-256).

The VM has no repository checkout, so copy the script there first:

```bash
scp infra/scripts/export-intake.sh <you>@<APP_HOST>:/tmp/
```

On the VM, run it as root (it uses `docker exec` on `hestia-postgres` and writes with `umask 077`):

```bash
sudo bash /tmp/export-intake.sh [target-dir] [since]
#   target-dir  default: ./intake-export-<UTC timestamp>
#   since       only submissions created on or after this date, for example 2026-12-01
sudo bash /tmp/export-intake.sh /root/intake-export 2026-12-01
```

Then copy the folder off the VM (`scp -r`) and delete it there. The exported data are personal data
and copyrighted course material: handle them like the database dumps. A different container name
can be set with `HESTIA_POSTGRES_CONTAINER`.

Submissions are deleted automatically after three years (`server/docs/privacy.md`, Intake
retention); exported copies are not. Log: `sudo docker logs hestia-server | grep -i 'intake retention'`.

## 8. Quick reference

```bash
hc ps                                              # state
sudo docker logs --tail 100 hestia-server          # server log
hc pull && hc up -d                                # refresh with the tag in .env
hc stop hestia-server                              # stop writes during a restore
ls -lh /opt/hestia/backups/hestia                  # backups
sudo rbg-cert --reinstall                          # certificate hook
gh workflow run "hestia CI/CD" --ref main -f image-tag=sha-<hash>   # Staging deploy / rollback
gh workflow run "hestia CI/CD" --ref vX.Y.Z -f environment=Production -f image-tag=vX.Y.Z
                                                   # Production redeploy / rollback (release tag)
```
