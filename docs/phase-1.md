# Phase 1 (R0 foundation) — status-only check-in proof

Implements the first proof of value from `IMPLEMENTATION_PLAN.md`: two adults
connect, one taps "I'm OK" with no location permission/data, the other sees who
confirmed and when; a check-in queued before revocation never reaches the
recipient; a third unauthorized account sees nothing.

## Run locally

```bash
# Server tests + Android build (no Docker needed; H2 in tests)
./gradlew :server:test :android:testDebugUnitTest :android:assembleDebug

# Real Postgres/PostGIS (production-shaped)
docker compose -f infra/docker-compose.yml up -d
WITHFAM_TEST_IDENTITY=true ./gradlew :server:bootRun
```

## What's in

- `server/` — Kotlin/Spring Boot, Spring JDBC + Flyway (`V1__phase1.sql`).
  Endpoints: test sessions (local only), circles, single-use invites, grants
  (owner derived from session), revoke, status-only `POST /v1/check-ins`
  (coordinates rejected, idempotent per device+clientEventId), authorized
  `GET /v1/feed` and `/v1/latest/{subject}` (404 when unauthorized).
  Visibility requires a grant active at observation time **and** now, so
  revocation hides already-uploaded and queued-then-uploaded events.
- `android/` — Kotlin/Jetpack Compose/Material 3 branded shell (Coral Pop
  tokens, Manrope), language chips (EN/ಕನ್ನಡ/हिन्दी), "I'm OK" with honest
  Queued state, pause purges the local queue. Not yet wired to the server.
- `contracts/openapi.yaml` — the Phase 1 API contract.

## Deviations / next steps

- Local JDK is 17; production target stays JDK 21 (raise toolchain before staging).
- Test identity replaces Firebase Auth only locally; Firebase ID-token
  verification, encrypted durable queue, journeys/SOS and real localization
  strings are R0/R1 follow-ups per the plan.
- Server tests use H2 (Docker unavailable in this environment); the Flyway
  Postgres/PostGIS migration is exercised via `infra/docker-compose.yml`.
