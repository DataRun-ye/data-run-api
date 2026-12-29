# Server Release Boundary

Role: durable server build, image, promotion, and rollback contract

Status: ACTIVE

## Stable Boundary

- `pom.xml` is the sole release-version owner.
- A release commit on `main` has tag `v<project.version>`.
- The application image is built once, as the staging candidate
  `kaswarah/datarunapi:<version>-staging-<12-character-commit>`. Release adds
  the tag `kaswarah/datarunapi:<version>-<12-character-commit>` to the same
  digest, and production pins that digest.
- Never build or deploy the application as `latest`.
- `/management/info` must report the Maven version and release commit after
  deployment.
- `deploy/production/compose.yml` owns the sanitized production topology.
- Its project name is `datarun` and its container name is `datarunapi`;
  changing either detaches the deployed container identity.
- Since the 2026-08-29 move from Google Cloud to Proxmox, production is two
  VMs on `pve.lab`:
  - API: `datarun-prod.lab` (192.168.1.110), project directory
    `/home/nmcp/datarun`. This Compose project owns exactly one container,
    `app`/`datarunapi`. There are no bundled database, nginx, or certificate
    services, and no named volumes. `datarunapi` is the only container on the
    VM: the leftovers inherited when it was cloned from the staging VM
    (local app, reference server, monitoring, local registry) were removed on
    2026-11-19. Their volumes, images and directories remain on disk.
  - Database: `datarun-prod-db.lab` (192.168.1.111), PostgreSQL 16 as a
    managed VM service with database and role `nmcpdb`, reached over TLS
    (`sslmode=require`). It is not containerized and `compose.yml` does not
    own it.
  - nginx and TLS termination are external to this repository.
  - `pg_hba-production.conf`, `provision-production-role.sql`, and
    `restore-prerequisites.sql` in `deploy/production/` are the DB VM's
    spec. The runtime role password lives only in
    `/etc/datarun-production/runtime-password` on that VM.
- Production secrets remain in the host environment. They are not committed or
  printed.
- The build compiles native code: GS1's Barcode Syntax Engine and its JNI
  binding, vendored in `third_party/gs1-syntax-engine`, become
  `target/native/libgs1encoders.so` in `process-classes`. The build host needs
  a C compiler (`cc`), `readelf` (binutils) and the JDK's JNI headers. The
  library is built for the host's architecture, and the build fails unless it
  is x86-64 and needs no glibc newer than the base image's, 2.31
  (`scripts/build/check-native-library.sh`, pom property
  `native.newest-glibc`); it needs 2.14 today. The image carries it, with the
  engine's licence, in `/app/native`, and the entrypoint passes
  `-Djava.library.path=/app/native`. Outside the image, the JVM finds it the
  same way: `java -Djava.library.path=target/native -jar
  target/data-run-api-<version>.jar`; the tests and `spring-boot:run` pass it
  themselves.
- The library is loaded only while the scanned-code check is on
  (`DATARUN_ACTIVATION_SCANNED_CODE_CHECK`, off unless true; spec D10 in
  `docs/features/scanned-code/`). On, the server fails to start when the
  library does not load or reads a known code wrongly
  (`Gs1SyntaxEngineStartupCheck`); since step 4 below replaces the container,
  `restart: always` then restarts the failing one until the previous image is
  restored or the switch is set back to false. Off, no native code is loaded or
  run, so setting it to false and recreating the container is the incident
  switch for the native code. 6.6.0 adds the variable to
  `deploy/production/compose.yml`: until the host's copy is replaced (step 3),
  the check cannot be switched on.

## Gate

```bash
scripts/release/verify.sh
scripts/release/build-image.sh --tar
```

The scripts require a clean tree. The gate runs the unit tests, production
build checks, JAR version/commit verification, and a local image-tar build.

Integration tests are deliberately outside the gate. Surefire excludes
`**/*IT*` and the gate's `verify` runs with `-DskipTests`, so no `*IT` class is
executed by `verify.sh`. Run them on demand with `./mvnw verify`. A coherent
test strategy is to be planned and built against the server surface that
exists at that time; until then the gate does not depend on integration
coverage.

## API v2 Proxy Rule

The proxy in front of the API must not compress `/api/v2` JSON responses:
nginx's gzip module turns a strong `ETag` into a weak one, and v2 commands'
`If-Match`, which needs strong comparison, then never matches. `gzip on` with
nginx's default `gzip_types` (text/html only) leaves JSON alone; adding
`application/json` or `application/problem+json` to `gzip_types` for the API
site breaks v2 commands. The application compresses JSON itself (production
profile) and keeps entity tags strong. The staging rehearsal checks that a v2
response's `ETag` stays strong when requested with `Accept-Encoding: gzip`.

## Staging

`deploy/staging/compose.yml` runs only the candidate API on
`product-staging.lab` (192.168.1.220) against `datarun_staging` on
`product-staging-db.lab` (192.168.1.221). It has its own JWT secret, Compose
project, and port; its ignored `.env` must never contain production
credentials.

Staging deploys an image, never a branch: the image staging validates is the
image production promotes. `deploy/staging/README.md` is the operator
procedure.

```bash
scripts/staging/publish-candidate.sh
DATARUN_STAGING_REHEARSAL=true scripts/staging/rehearse.sh
```

Use the second command alone when the image has not changed. Each deploy
rewrites the staging host's `.env`, so a feature switch is set for the deploy
in the caller's environment, as `true` or `false`; for example
`DATARUN_ACTIVATION_SCANNED_CODE_CHECK=true DATARUN_STAGING_REHEARSAL=true
scripts/staging/rehearse.sh`. Switches not set stay off.

A release that adds or changes code behind a switch rehearses it both ways:
first with the switch on, checking what it turns on (for the scanned-code
check: the start log line "GS1's Syntax Engine 1.4.1 loaded", and one upload
refused with E4130 by the engine, using a bracketed code with a wrong check
digit such as `(00)069733250000000015`; a raw code is refused before the engine
opens, so it does not test the engine), then deployed again with it off, as
production starts.
Otherwise the first run of that code would be production's.

Turning a switch on in production, on the owner's go: keep the host `.env` as
the rollback copy, set the switch to `true` in `.env`, recreate the `app`
service, and watch health and the start log. If the app is not healthy, set it
back to `false` and recreate the service again. To baseline
staging against production without building, set `DATARUN_API_IMAGE` to the
image production is running and rehearse; Liquibase then has nothing to apply.

Before promotion, verify health and `/management/info`, then smoke login,
configuration reads, and one ordinary idempotent submission upload.

## Release

Promote the rehearsed staging image by digest; never rebuild it for release.
The image carries its build time (`/management/info` reports it as `built`),
so a rebuild of the same commit is a different, untested image.

1. Fast-forward `main` to the candidate's commit (named in its tag and in
   `target/staging/candidate.env`) and tag `v<version>` there.
2. Add the release tag to the candidate's digest, then check that the tag
   resolves to that digest:

   ```bash
   docker buildx imagetools create --prefer-index=false \
     --tag kaswarah/datarunapi:<version>-<commit> kaswarah/datarunapi@<digest>
   docker buildx imagetools inspect kaswarah/datarunapi:<version>-<commit>
   ```

   Without `--prefer-index=false`, buildx wraps the image in a new index with
   a different digest.
3. Back up PostgreSQL. On the production host, keep the current `.env` as the
   rollback copy and set `DATARUN_API_IMAGE` to
   `kaswarah/datarunapi:<version>-<commit>@<digest>`. If the release changes
   `deploy/production/compose.yml`, also keep the host's current `compose.yml`
   as the rollback copy and replace it with the release's; the host copy is not
   updated otherwise.
4. Validate Compose, then pull and replace only `app`.
5. Verify health and `/management/info`; smoke login, configuration sync, and
   one ordinary submission.
6. Publish the GitHub release with the digest and the rollback image.

Liquibase expands a `${}` parameter before it computes a changeset's checksum: setting, changing or removing a
lock-timeout override (such as `outboxIndexLockTimeout`) after its changeset ran makes every later start fail
validation, so set one only for the start that runs that changeset.

Required host values are documented in `deploy/production/.env.example`.
Keep the existing `DATARUN_JWT_BASE64_SECRET` unchanged unless key rotation and
reauthentication are the explicit purpose of a separate release.

## Rollback

Restore the recorded previous image and replace only `app`:

```bash
docker compose pull app
docker compose up -d --no-deps app
```

An incompatible migration requires its own rollback plan before release.

**A start killed while Liquibase applies a changeset** (the container stopped
or killed, the host restarted) leaves Liquibase's lock held. The changeset's
transaction rolls back with its session, so nothing of it is applied, but the
lock row stays: `databasechangeloglock.locked` is true. Every image runs
Liquibase at start, the new one and the rollback image alike, so neither
starts until the lock is released: each logs "Waiting for changelog lock" for
five minutes, then fails. A long changeset makes the window long, such as the
journal position's backfill (`20261218-01`), which rewrites every journal
item once. Before starting either image:

1. Confirm no session still runs the migration. A killed start's session can
   run on until it next talks to its client; end it, and its transaction rolls
   back:

   ```sql
   SELECT pid, application_name, state, now() - query_start AS running,
          left(query, 60)
   FROM pg_stat_activity
   WHERE datname = current_database() AND state <> 'idle';
   -- only for the killed start's own session:
   SELECT pg_terminate_backend(<pid>);
   ```

2. Release the lock:

   ```sql
   SELECT locked, lockgranted, lockedby FROM databasechangeloglock;
   UPDATE databasechangeloglock
   SET locked = false, lockgranted = NULL, lockedby = NULL
   WHERE id = 1;
   ```

3. Start the image wanted. The new image applies the changeset again from its
   start; the rollback image starts as before, since nothing was applied.

Never stop or restart the application while it applies migrations
(`active-production-interface.md`, Migrations at deploy time).
