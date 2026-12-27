# Deployment

> **Note (one server):** the three apps now run as one server. Staging is deployed from the
> repository: `infra/compose.prod.yaml` (one Postgres with the roles from `infra/postgres/init`,
> `hestia-server`, the three clients' nginx containers, backup) by `.github/workflows/hestia-cicd.yml`
> into `/opt/hestia/app`; a GitHub release deploys the same to Production. The separate per-app
> deployment described below is retired. The guides for the whole application are [`infra/docs/setup-guide.md`](../../infra/docs/setup-guide.md) and [`infra/docs/operations-manual.md`](../../infra/docs/operations-manual.md).

The app is deployed as four containers via `compose.prod.yaml`:

- **postgres** — pgvector database (private to this app)
- **server** — Spring Boot server (private, heap sized from `mem_limit`)
- **web** — nginx serving the client build and proxying `/api` to the server
- **backup** — daily `pg_dump` of the database into a host directory (see [Backups](#backups))

None of these publish a host port. TLS and host ports 80/443 are owned by the **shared
Traefik proxy** (`infra/traefik/`, see its README), which routes `https://<host>/learninggoalhub/*`
to the `web` container and strips the prefix. Each app on the VM stays fully isolated —
only the `web` container joins the shared `hestia-edge` network; database and server do not.

Local dev still uses `compose.yaml` (Postgres only) with `vite`/`bootRun`.

## Target VMs

Chair Hestia VMs, reachable only via the **LRZ VPN** over SSH with your own TUM identifier:

- `<VM_HOST of the Staging environment>` — test
- `hestia.aet.cit.tum.de` — prod

## One-time VM setup (shared, do once per VM)

The TLS certificate and the shared proxy are set up once and serve every app on the VM:

```bash
# 1. Provision the RBG TLS certificate (pre-installed tool; covers the VM's hostname).
sudo rbg-cert --force-request   # wait ~5 min, then:
sudo rbg-cert                    # installs into /var/lib/rbg-cert/live/

# 2. Create the shared network the apps attach to.
sudo docker network create hestia-edge

# 3. Start the shared Traefik proxy (owns 80/443, terminates TLS).
sudo docker compose -f infra/traefik/compose.yaml up -d
```

If the VM hostname differs, adjust the cert filenames in `infra/traefik/dynamic_conf.yml`.

## CI/CD

Images are built by GitHub Actions and pushed to **GHCR**, then deployed onto the VM over SSH
by the shared ls1intum reusable workflows (`.github/workflows/learninggoalhub-cicd.yml`):

| Trigger | Images built | Deploy |
| --- | --- | --- |
| Pull request | `…/learninggoalhub/{server,client}:pr-<N>` | — (build only, validation) |
| Push to `main` | `…:sha-<commit>` | → **Staging** (automatic) |
| GitHub Release `vX.Y.Z` | `…:vX.Y.Z` | → **Production** (waits for approval) |
| Manual (`workflow_dispatch`) | per branch | → chosen environment/tag |

Every run does the checks: the server test suites (Testcontainers, on the runner's Docker)
and the client's lint, typecheck and tests. The images are built at the same time; the
deploy waits for all checks, so a red test never deploys. After a deploy, a smoke-test job
SSHes to the VM, waits for the server container's healthcheck (`/actuator/health`, which
includes the database) and requests the client, `/api/courses` through nginx, and the
public route through Traefik. A failing check fails the workflow run; the new containers
stay up, so roll back by deploying the previous tag (`workflow_dispatch` with
`image-tag`).

Build and deploy both run on GitHub-hosted runners via the shared ls1intum reusable
workflows, like the other chair apps (e.g. Hephaestus). The VMs sit behind the LRZ VPN, so the
deploy workflow reaches them over SSH **through the chair's shared deployment gateway/bastion**
(`DEPLOYMENT_GATEWAY_*`, provided as organization-level secrets/variables and pulled in via
`secrets: inherit`). The reusable workflow writes `.env` on the VM from the repository's
Actions secrets/variables (plus the injected `IMAGE_TAG`), then runs `docker compose pull && up -d`.

Images are `ghcr.io/ls1intum/hestia/learninggoalhub/{server,client}:<tag>`. The server image
is built from the repo root (multi-module Gradle build); the client from its own directory.

### GitHub setup (one-time, per repo — needs repo admin)

Create two **Environments** (Settings → Environments) named `Staging` and `Production`.
`Production` gets a *required reviewer* so its deploys pause for approval; `Staging` stays
unprotected. The environments only gate deploys and hold no values.

Secrets and variables are set once for the whole repository (Settings → Secrets and variables →
Actions → **Repository** secrets / variables). Every app in the monorepo deploys from the same
set, so app-specific values carry the app name as a prefix:

- **Secrets:** `VM_SSH_PRIVATE_KEY` (SSH access to the VM), `LEARNINGGOALHUB_POSTGRES_PASSWORD`,
  `LEARNINGGOALHUB_LOGOS_API_KEY` (chat and vision), and the service keys
  `LEARNINGGOALHUB_API_KEY_EXAMLENSE` and `LEARNINGGOALHUB_API_KEY_WORKSHOPPER` (each consuming
  server sends its key in `X-Api-Key`; generate with `openssl rand -hex 32` and give the same
  value to that app's deployment)
- **Variables:** `VM_HOST`, `VM_USERNAME`, `APP_HOST` (the VM's FQDN, must match the TLS cert
  SAN), and optionally `POSTGRES_DB`, `POSTGRES_USER`, `JAVA_OPTS`, and
  `LEARNINGGOALHUB_ENFORCE_SERVICE_KEYS` (defaults to `true`: the service-only endpoints reject
  requests without a key; `false` lets any logged-in caller reach them)

The server's Spring profile defaults to the deploy target (`ENVIRONMENT`, written into `.env` by
the deploy). `Staging` is a profile group for `local`, so hestia-test, which TUM login does not
know, signs every request in as a dev user; `Production` keeps the TUM login.

The `DEPLOYMENT_GATEWAY_*` gateway secrets/variables are shared org-level config — they do not
need to be set per repo. Everything except the connection keys is written verbatim into `.env`
on the VM, so any value `compose.prod.yaml` references must exist as a secret or variable here.

### VM setup (one-time, per VM)

The reusable workflow SSHes in (via the gateway) and runs compose, so the VM just needs a
deploy user with Docker access and the workflow's public key:

```bash
sudo adduser github_deployment --disabled-password
sudo usermod -aG docker github_deployment
sudo mkdir -p /opt/hestia/learninggoalhub && sudo chown -R github_deployment /opt/hestia

# Authorize the deploy key: put its PUBLIC key in github_deployment's authorized_keys and
# store the PRIVATE key as the VM_SSH_PRIVATE_KEY repository secret; set VM_USERNAME=
# github_deployment and VM_HOST to this VM's address (as reachable from the gateway).
```

The server also needs the SAML service-provider key pair, which is not part of the image or the
repository. `compose.prod.yaml` mounts it read-only from `/opt/hestia/secrets/saml`:

```bash
sudo mkdir -p /opt/hestia/secrets/saml
# copy the key pair registered with TUM's IdP as exactly these two files:
#   /opt/hestia/secrets/saml/private-key.pem
#   /opt/hestia/secrets/saml/certificate.crt
sudo chmod 600 /opt/hestia/secrets/saml/private-key.pem
```

Without the files the server fails at startup; the healthcheck and the CI smoke test then report it.

### Manual deploy / fallback

If CI is unavailable, deploy by hand from a checkout of the repo on the VM (images must
already be in GHCR; `docker login ghcr.io` first if the package is private):

```bash
cd <repo>/apps/learninggoalhub
cp .env.example .env        # fill LEARNINGGOALHUB_{POSTGRES_PASSWORD,LOGOS_API_KEY}, APP_HOST; set IMAGE_TAG
sudo docker compose -f compose.prod.yaml --env-file .env pull
sudo docker compose -f compose.prod.yaml --env-file .env up -d
```

The app is then served at `https://<APP_HOST>/learninggoalhub/`.
`docker` needs `sudo` on these VMs unless your user is in the `docker` group.

### Notes

- The API keys and the Postgres password live only in the repository's Actions secrets (and the
  generated `.env` on the VM) — never committed.
- `APP_HOST` must match the TLS cert SAN and drives the Traefik labels in `compose.prod.yaml`. The
  path prefix `/learninggoalhub` is fixed: it is written into those labels and into the client's
  Vite `base`, so changing it means editing both.
- The LLM rate limit counts clients by the leftmost `X-Forwarded-For` address. That address is
  trustworthy only because Traefik replaces any `X-Forwarded-*` headers a client sends (its default
  while `forwardedHeaders.insecure` and `trustedIPs` are unset) and the server and client
  containers publish no host ports. Do not trust forwarded headers in Traefik, and do not expose
  either container directly, without moving the client address resolution to a trusted-proxy list.
- On the small (~4 GB) shared VM the server is capped to `mem_limit: 1500m` (heap = 70%).

## Backups

The `backup` container writes a `pg_dump` custom-format dump of the database once a day (and once
whenever the container is recreated) to `BACKUP_DIR` on the host, default
`/opt/hestia/backups/learninggoalhub`, named `learninggoalhub-<YYYYMMDD-HHMMSS>.dump`. Dumps older
than `BACKUP_KEEP_DAYS` (default 14) are deleted after each successful dump, so failing dumps never
remove the last good ones. A failed dump leaves no file and logs `backup FAILED`:

```bash
sudo docker logs learninggoalhub-backup      # one line per dump
ls -lh /opt/hestia/backups/learninggoalhub
```

The dumps live on the same VM as the database. They cover a removed volume, a bad migration or a
destructive request, not the loss of the VM itself; copy them off the VM for that.

### Restore

Stop the server so nothing writes during the restore, restore the chosen dump into the running
postgres container, then start the server again (from the deployment directory,
`/opt/hestia/learninggoalhub` for CI deploys):

```bash
sudo docker compose -f compose.prod.yaml --env-file .env stop server
sudo docker compose -f compose.prod.yaml --env-file .env exec -T postgres \
  pg_restore -U learninggoalhub -d learninggoalhub --clean --if-exists --no-owner \
  < /opt/hestia/backups/learninggoalhub/learninggoalhub-<timestamp>.dump
sudo docker compose -f compose.prod.yaml --env-file .env start server
```

`--clean --if-exists` drops and recreates every object in the dump, so the tables and the Flyway
history return to the dump's state; objects created after the dump are left in place. To start
from an empty database instead, restore after `docker compose down -v` and `up -d postgres`.

### Check that a dump restores

A dump that was never restored is not yet a backup. `scripts/verify-backup.sh` restores a dump into
a disposable Postgres container, prints the rows of every table and the Flyway version, then starts
the server image against that copy and checks that it turns healthy and that `/api/courses` serves
as many courses as the copy holds. The live database is not touched, and the script removes its
containers when it ends. Run it on the VM after the first deploy and after every migration that
rewrites data, against the newest dump. The deploy only places the compose file on the VM, so copy
the script there first:

```bash
scp apps/learninggoalhub/scripts/verify-backup.sh <user>@<vm>:/tmp/   # from a clone
sudo bash /tmp/verify-backup.sh "$(ls -t /opt/hestia/backups/learninggoalhub/*.dump | head -1)"   # on the VM
```

The second argument picks the server image (default `…/learninggoalhub/server:latest`); `none`
checks the restore alone. The server runs Flyway on the copy, so a dump from before a migration
also proves that the migration applies to real data. The script needs about 1.5 GB of free memory
for the server; on the VM, run it when no extraction is running.
