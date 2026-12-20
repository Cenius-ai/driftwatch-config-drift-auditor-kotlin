# INSTALL — Driftwatch Config Drift Auditor

Full step-by-step setup. If you just want to run it, the two commands in
[README quickstart](README.md#quickstart) are enough.

## 1. Prerequisites (system — not installed by any script here)

| Requirement | Version | Why |
| --- | --- | --- |
| JDK | **21** (`JAVA_HOME` set) | Kotlin/JVM + Gradle toolchain |
| Gradle | not required | the repository commits the Gradle 8.7 wrapper (`sh gradlew`) |
| Disk | ~600 MB | Gradle distribution + dependency cache + build output |
| Network | first run only | Gradle downloads its distribution and dependencies |

No database server, no Docker, no Node, no Python. Persistence is embedded H2 at
`./data/driftwatch` (relative path, auto-created).

```bash
java -version   # must report 21.x
```

## 2. Install project dependencies and compile

```bash
sh install.sh
```

What it does, in order:

1. creates `./data` and copies `.env.example` → `.env` when `.env` is missing, then generates a 32-byte
   `SESSION_SECRET` into it (idempotent — an existing value is never replaced);
2. `sh gradlew classes` — downloads Gradle 8.7 once, resolves Kotlin 2.0.21 and Ktor 3.0.3, compiles;
3. `DRIFTWATCH_SEED_ONLY=1 sh gradlew run` — creates the schema and seeds the demo estate, prints the
   row counts, then **exits without binding a port**.

The script is idempotent: re-running it is safe (the seed skips a non-empty inventory).

## 3. Seed (also happens automatically on first boot)

The seed step is its own entrypoint and never serves HTTP:

```bash
DRIFTWATCH_SEED_ONLY=1 sh gradlew run --console=plain
```

It creates, only when the database is empty:

* the two operator accounts (`cenius@cenius.ai` / `cenius`, `mira.okafor@driftwatch.dev` / `driftwatch`)
  with bcrypt hashes produced by the app's own hasher;
* 4 host groups with 33 declared package/setting baseline keys;
* 14 hosts with recorded values, deliberately including missing keys, a root-login regression and
  stale agents;
* 7 historical weekly audit runs plus one live run (13 findings), so the dashboard, the drift report
  and the trend chart all render real data on first paint.

## 4. Run in development

```bash
sh gradlew run --console=plain
```

* Binds `0.0.0.0:8080` (override with `PORT`).
* Startup line: `Driftwatch is listening on http://0.0.0.0:8080 (APP_ENV=development)`.
* First boot self-heals: schema creation and seeding run on the normal boot path, so a warm container
  that skipped `install.sh` still comes up populated.

## 5. Run the tests

```bash
sh gradlew test
```

Tests use an in-memory H2 database and the real HTTP application (Ktor `testApplication`), so they
need no network and no external services. The HTML report lands in
`build/reports/tests/test/index.html`.

## 6. Production notes

* Set `APP_ENV=production` **behind HTTPS** — that switches the session cookie to `Secure`.
* Supply `SESSION_SECRET` (32+ characters) from your secret store. `install.sh` generates one
  into `.env` on first run; a value that is too short or a placeholder aborts startup, and
  `APP_ENV=production` refuses to start without one.
* Set `SEED_DEMO_DATA=false` on a fresh database to skip the demo estate entirely.
* Remove the demo accounts before exposing the app: either start with `SEED_DEMO_DATA=false`, or
  delete the two seeded rows from `users` after creating your own operator.
* One instance per database file. H2 file mode does not accept concurrent writers from separate JVMs.

## 7. Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| `Unable to access jarfile gradle/wrapper/gradle-wrapper.jar` | wrapper files missing from the checkout | re-clone; the wrapper is committed |
| `Address already in use` | an earlier `gradlew run` is still alive | stop it (`pkill -f dev.driftwatch.ApplicationKt`) |
| `Database may be already in use` | two JVMs on the same H2 file | stop the other process |
| Login page loads but sign-in bounces | cookies blocked by the browser | allow cookies for the origin; the session cookie is `HttpOnly`, `SameSite=Lax` |
| Gradle download timeouts | no network on first run | pre-warm the cache or run once with network access |
