# WithFam Android implementation plan

Decision proposal for Rahul · Based on [PRD v1.0](India-Family-Safety-Master-PRD-v1.0.md) and [Human Link / Coral Pop v2](WithFam-Coral-Pop-Brand-Guidelines.pdf)

**First proof of value** — Two adults connect. One taps “I'm OK” without granting location access. The other sees who confirmed it and when. Repeat offline, revoke before reconnecting, and prove the queued update never reaches the recipient. This tests the central promise before investing in continuous tracking.

## 1. Technology decisions

| Layer | Choice | Reason and boundary |
|---|---|---|
| Android | Kotlin, Jetpack Compose, Material 3, ViewModel, StateFlow, coroutines, Hilt, Room, Retrofit/OkHttp | Direct control of permissions, lifecycle and battery tests. Start with min SDK 26 provisionally. Confirm device reach and current Play target before release. |
| Location | Google Play services Fused Location Provider, visible location foreground service for trips, WorkManager for deferred retries | Phone supplies fixes independently of map rendering. Pilot on validated GMS devices. Manual check-ins work without GPS. |
| Maps | Google Maps SDK for Android with Maps Compose | Optional viewer and destination picker. Benchmark Mappls before committing to paid search. |
| Server | Kotlin/JVM, Spring Boot, Spring Security, Spring JDBC, Flyway, Gradle Kotlin DSL, JDK 21 | One language across Android and server. Keep SQL, permission checks and transactions explicit. A single deployable application also runs scheduled jobs and notification workers. |
| Storage | PostgreSQL with PostGIS on Amazon RDS | Transactions cover permissions and delivery. Use spatial queries only where coordinates are explicitly shared. No Redis or Kafka dependency for pilot. |
| Identity and alerts | Firebase Authentication with Google or verified email, Firebase Cloud Messaging (FCM) | Verify ID tokens using Firebase Admin SDK on server and enforce WithFam device sessions separately. Keep circle permissions and durable alert state in PostgreSQL. Defer phone OTP until cost and compliance review. |
| Deployment | AWS Mumbai (ap-south-1), Docker on EC2, HTTPS reverse proxy, private RDS, CloudWatch, Secrets Manager | Pilot with one API host and managed backups. Single host can go down. Require redundancy and restore drills before public launch. Confirm regional offerings and processor terms before real data. |

The PRD chooses Spring Boot. Kotlin on the server, Firebase Auth and the specific AWS setup are implementation recommendations. Use native Swift/SwiftUI later if iOS demand warrants it. Reuse the API contract and behavioral test fixtures. A cross-platform UI would still require platform-specific location and power testing.

## 2. What the user sees

| Surface | Implementation and acceptance |
|---|---|
| Welcome | English, ಕನ್ನಡ or हिन्दी first. Explain adult eligibility, limitations, purpose and withdrawal. Record notice version and language. Ask permissions only at the relevant action. |
| Home | Show last confirmed update, source, age, expected arrival and my current sharing audience. Offer Start Journey, I'm OK and Emergency Contacts. Make Pause/Stop visible. No map initialization or inferred “safe” state. |
| Family and Privacy | Single circle for pilot. Single-use expiring invitation, acceptance, separate sharing choice for each viewer, expiry and precision preview. Support ignore, revoke, block, leave, report, session removal, export and deletion. |
| Places and Journey | Owner names or pins a destination locally, selects recipients, mode, deadline and grace period. Preview exactly what leaves the phone. Only the traveller extends or stops. Show owner summary and scoped recipient activity. |
| Map | Open on demand. Exact pin with accuracy ring or approximate area with timestamp. Distinguish stale with text and styling. Remove inaccessible points immediately on known revocation. Status-only has no pin. Text view survives map errors. |
| Activity and SOS | Separate practice from real alerts. Accessible deliberate confirmation, recipient list, per-contact delivery evidence, cancel/resolve and user-operated dialer. Make offline failure prominent. |
| Health and Help | Owner-only permission, last capture/upload, battery restrictions, notification test, service status, support hours, safety limits and settings links. Coarse battery sharing is opt-in and separately scoped. |

### Brand acceptance

Use the [supplied tokens](WithFam_CoralPop_Final/Developer%20Resources/brand-tokens.json) for light and dark themes. Coral #FF596A actions take ink #150B14 labels and a visible outline on pale backgrounds. Use #FFF5F3 canvas, white surfaces, #231725 text and #FFE0BA accents. Reserve semantic tokens plus distinct icons and words for arrived, paused, warning and SOS. Avoid coral body text on white.

Use Manrope 700 headings and 400 body at 16–18sp with Noto Sans Kannada and Devanagari fallbacks. Test TalkBack, 48dp targets, large text, dark mode, reduced motion and long translations. Have fluent speakers review consent and urgent messages. Use “Arrival not confirmed by 7:15 pm” when evidence is missing.

Integrate the supplied Developer Resources/android-res launcher, themed icon, notification silhouette and splash symbol. Preserve Human Link geometry, one stroke of clearance and exact WithFam capitalization. Use original outlined wordmark at adequate width. Verify launcher masks, notification contrast and splash on real phones. The page 7 mockup illustrates the identity. PRD §5 governs Home.

## 3. Build sequence and ownership

Weeks indicate effort sequencing for a small team. Rahul owns product decisions and can take both development roles sequentially. Re-estimate after R0. Approval and recruitment can extend elapsed time.

| Window | Owner and dependencies | Work and exit evidence |
|---|---|---|
| Weeks 1–2 · Discovery | Rahul, Android, privacy reviewer | Interview consenting adult commuters and relatives separately. Test understanding of pause, late arrival and stale pins. Draw data flows and abuse cases. Benchmark maps, verify auth and hosting, agree device matrix and draft notices. Record vendor and scope decisions. |
| Weeks 3–5 · R0 | Android + backend, synthetic data | Deliver two-device check-in and revoke scenario. Add synthetic journey, location health, encrypted retry queue, simulated receipt and offline replay. Compare adaptive and fixed sampling on real phones. Exit with automated negative access tests, battery report and demo recording using fixtures. |
| Weeks 6–8 · R1 foundation | Backend + Android, after R0 | Managed identity, eligibility, sessions, invitations, grants, block/leave, device queue, places, local arrival engine, approximate mode, authorized map, localized screens. Verify cross-circle denial and no location egress in status-only. |
| Weeks 9–11 · R1 journeys and alerts | Android + backend + QA | Durable deadlines, expiration, manual SOS and practice, receipts, acknowledgement, notification preferences, support console, data rights and purge jobs. Exercise service outage, cancellation races and denied permissions. Require privacy review and approved test distribution before households join. |
| Weeks 12–15 · Controlled pilot | Rahul + QA + independent reviewers | Start with staff test accounts, then a small consenting cohort. Expand to 30–50 adult households only after early gates pass. Gather labeled journeys, weekly repeat use, opt-outs, support burden and cost per active household. Fix issues and repeat tests. |
| Week 16 onward · R2 decision | Rahul + operations | Require test evidence below, independent review, store approval, support coverage, incident rehearsal and written go/no-go. Stage rollout, monitor regressions and pause or roll back on breaches. |

**P0 coverage by workstream** — Identity and consent FR-01–05, 26. Status, location and offline behavior FR-06–14, 23. Places and journeys FR-15–19. Alerts FR-20–22, 24, 31. Localization, rights, operations and store FR-25, 27–30, 32. Assign each ID a test, owner, build and evidence link in the release checklist.

Defer FR-33–40 including paid convenience, guest links, multiple circles, iOS, crash detection and partnerships. Keep safety and privacy controls free. Exclude minor accounts, hidden monitoring, remote activation, audio capture and automatic dispatch.

## 4. Repository and first ten working days

Keep existing assets and documents. Add android/ for the Compose app, server/ for Spring modules, contracts/ for OpenAPI and event fixtures, infra/ for local Docker Compose and AWS configuration, and docs/ for decisions, threat model, test evidence and runbooks. Keep production credentials and user traces out of Git.

1. **Days 1–2** — Freeze P0, interview adults, diagram consent, define supported phones and create a risk register. Specify the first two accounts and a third unauthorized test account.
2. **Days 3–4** — Scaffold Gradle builds, local PostgreSQL/PostGIS, Flyway and CI. Add Compose theme, launcher assets and translated Home fixture. Define event schemas before wiring clients.
3. **Days 5–6** — Implement test identity restricted to local builds, circle membership, grant and check-in endpoints. Run PostgreSQL integration tests using Testcontainers. Confirm the third account cannot fetch or subscribe.
4. **Days 7–8** — Connect two phones to staging over HTTPS. Implement queued, accepted and expired UI states. Simulate flight mode, process death and duplicate submission. Inspect payloads for forbidden fields.
5. **Days 9–10** — Run revoke-before-reconnect test, map benchmark and initial power baseline. Review failures, publish device results and decide whether to proceed to R0 location work.

CI on pull requests runs Android lint, Kotlin tests, server integration tests, migration checks, API compatibility, secret and dependency scans. Run emulator UI and replay suites nightly. Use separate development, staging and production identities, signing keys, databases and Firebase projects.

## 5. Server contract and persistence

Model identity, circles, sharing, journeys, alerts, privacy and operations as separate Spring packages. Use HTTPS REST under /v1. Foreground viewers can subscribe via server-sent events with bounded polling fallback. Emit change IDs and fetch the current authorized representation. Never keep a background socket alive for tracking.

| Proposed endpoints | Required behavior |
|---|---|
| POST /sessions, DELETE /sessions/{id} | Verify provider identity and verified email where applicable, bind device, revoke sessions and invalidate associated push registration. |
| POST /circles, /invites, /invites/{token}/accept | Store invite digest, enforce expiry, rate limits and atomic single use. Redact invitation URLs from access logs. Membership alone grants no visibility. |
| POST /grants, DELETE /grants/{id}, POST /blocks | Derive owner from session. Store viewer, purpose, scope, precision, valid interval, version and revocation. Revoke related access on block or leave. |
| POST /check-ins, /events/batch, GET /feed, /latest/{subject} | Strict payload variants, per-event results, grant validation at event time and now, freshness and monotonic update. Never authorize by caller-supplied owner ID. |
| POST /journeys, /journeys/{id}/extend, /journeys/{id}/stop | Commit deadline and grace atomically. Return server confirmation. Offline draft must say deadline monitoring is inactive. |
| POST /alerts, /alerts/{id}/receipt, /alerts/{id}/ack, /alerts/{id}/cancel | Bind receipt and acknowledgement to intended recipient. Separate practice channel and real state. Reject stale versions. |
| POST /exports, /deletion-requests, /reports | Reauthenticate sensitive actions, isolate owner data, return job status and audit completion. Provide web deletion route too. |

**Data layout** — users, devices, sessions, consent_records, circles, memberships, invites, grants, blocks, journeys, status_events, latest_locations, alerts, alert_recipients, outbox, deletion_jobs and audit_events. Use UTC timestamptz, foreign keys, unique event IDs per device and indexes for active grants, due journeys and pending jobs. Key latest location by grant and version. Restrict geography(Point,4326) to authorized exact data. Keep approximate cells separate. Use GiST and ST_DWithin in metres only for approved spatial queries.

**Concurrency** — Serialize grant changes and writes against the same grant row. On revoke, invalidate latest data, subscriptions and pending deliveries. Recheck access before reads, retries, export and push. No history backfill after a new grant. Write state and outbox in one transaction. Workers claim due rows with leases, retry transient failures with jitter and deduplicate by event, recipient and channel. Test worker death after provider acceptance. Clients deduplicate repeated notifications.

## 6. Location and journey rules

- **Off/manual** — Stop collection. Manual confirmation sends only authorized status and time. Status-only automatic arrival evaluates owner-approved zones locally. Keep zone center on device and exclude raw fixes from queues, analytics, backups and server payloads.
- **Approximate** — Convert to a stable coarse area on device before persistence or upload. Prevent repeated samples from exposing exact fixes. Test separate scopes when two viewers have different permissions.
- **Temporary exact** — Start while the app is visible with permission, show ongoing notification and Stop, enforce expiry locally and on server. Request fixes every 15–30 seconds experimentally. WorkManager handles deferred delivery. [Android foreground service restrictions](https://developer.android.com/develop/background-work/services/fgs/service-types) govern implementation.
- **Balanced** — Feature flag off initially. Test 60–180 seconds moving and 5–15 minutes stationary. Enable only after permission, store, accuracy and battery gates. Otherwise retain user-started journeys and manual updates.
- **Quality** — Track observed time, monotonic age, boot epoch, accuracy, source, device sequence and server receipt separately. Reject implausible or duplicate points. Mark unknown clock quality uncertain. Start with stale after 120 seconds for trips. Late upload never refreshes observation time.
- **Arrival experiment** — With distance d and reported accuracy a in metres, enter candidate when d + a ≤ 100 and exit candidate when d − a ≥ 130. Require two or more fresh eligible fixes spanning 90 seconds, no gap above 120 seconds. Reset on uncertainty. Treat geofence callbacks as hints. Replay drive-bys, adjacent buildings, tunnels and noisy boundaries. Tune with labeled results.
- **Deadline** — Server job checks active trip at deadline plus grace, even if sender is offline. Atomically record one unconfirmed event if no eligible arrival. Reconcile delayed evidence with original observation time. Never infer danger, safety or dispatch. Show manual and detected arrivals separately.
- **Offline** — Encrypt queued payloads using a reviewed library with Android Keystore protection. Cap at 5,000 events or 24 hours, with shorter grant TTL taking precedence. Stop locally and purge affected queue on pause. Display pending server revocation while offline. Prioritize revocations and urgent alerts over bulk sync. Test reboot, clock change, token expiry, storage pressure, 429/500 and 30-second, 5-minute and 30-minute outages.

## 7. Alert delivery and operations

Track each recipient independently through local creation → server acceptance → provider acceptance → explicit device receipt → human acknowledgement. Record failure, expiry, cancellation and resolution separately. Acknowledgement cannot establish that help arrived. Send generic pushes with opaque IDs, fetch details after authentication and respect preview settings. Separate routine quiet hours from urgent user-visible alerts. Explain OS notification limits. Offer the system dialer for 112 with user confirmation. Use simulated dialer intents in tests.

Provide a staff console with MFA, role-based access, audited support actions, delivery metadata and abuse reports. No routine location view. Document how to disable new live sessions, preserve stop controls, communicate an outage, recover a database and handle suspected unauthorized disclosure. Alert operators on overdue jobs, outbox lag, failed purges, receipt drops and elevated errors. Assign a primary responder and backup before public release.

Provisional retention from PRD §11 — latest exact only, purge promptly at revoke/expiry and cap stale records at 24 hours. Raw route history disabled. Coarse status and SOS metadata up to seven days. Omit SOS coordinates by default. Require separate consent and a short approved TTL if enabled. Test expiry, export, deletion and replay of deletion tombstones after backup restore. Review processor terms, statutory logs, eligibility, notices and grievance procedures with Indian counsel. Server-readable sharing must not be marketed as end-to-end encrypted.

## 8. Vendor validation and cost controls

Compare Google and Mappls on 30–50 public destinations across Bengaluru and a tier-2 city, including local-language queries, apartment gates, metro exits and ambiguous names. Record correct entrance selection, wrong matches, p95 response time on weak networks, attribution, permitted storage and cost per completed destination. Choose Mappls if measured coverage and commercial terms justify the change. Keep map rendering separate from search and phone fixes.

Start with manual labels and dropped pins. Avoid automatic reverse geocoding, Routes and ETA. Restrict Android keys by application ID, signing certificate and API. Keep server keys private. Check [Google India pricing and eligibility](https://developers.google.com/maps/billing-and-pricing/pricing-india) before enabling paid APIs. Set quotas and budget alerts. Preserve check-ins when map quotas fail.

Use [RDS PostGIS setup](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/Appendix.PostgreSQL.CommonDBATasks.PostGIS.html) in staging. Restrict database connectivity to the application. Before R2 deploy multiple API instances behind a load balancer across availability zones, Multi-AZ database and tested point-in-time recovery. Use backward-compatible migrations and rehearse rollback.

At 200 events/device/day, 1,000 active devices produce 6 million monthly events and about 23 events/second at a 10× burst. Repeat at 10k and 100k simulated devices, including reconnect spikes and viewer fan-out. Measure actual requests, bytes, storage, backups, logs, auth, support and map SKUs. Divide total monthly spend by active households. Obtain a Mumbai quote and set a budget ceiling before pilot expansion. These are load assumptions, not a hosting quote.

## 9. Release scorecard

Record build, device, OS, sample size, numerator, denominator and failures for every result. Separate connected, offline, denied and unsupported cases. Targets below come from PRD §12 and remain unverified.

| Gate | Evidence required |
|---|---|
| Backend | Controlled p95 reads below 300 ms and ingest acknowledgement below 500 ms. Public availability target 99.9% monthly. Restore drill with ≤15 minutes data loss and ≤60 minutes recovery. |
| Freshness and battery | Connected trip age median below 30 seconds and p95 below 120 seconds. Balanced mode median extra drain ≤5 percentage points over matched 24-hour baseline. Test low-memory and recent Samsung, Xiaomi, vivo, OPPO, realme and Pixel devices with screen off, Doze and battery saver. |
| Arrival | ≥95% eligible labeled arrivals confirmed and fewer than two false notifications per 100 journeys. Count uncertain cases and misses. Disable unreliable automation if gates fail. |
| Practice SOS | ≥95% explicit device receipts within 30 seconds in controlled connected samples with permissions. Track human acknowledgements separately. Investigate every missed delivery. |
| Consent and privacy | Zero unauthorized reads or streams, no raw status-only coordinates, all revoke/delete/restore tests pass. No unresolved high or critical security findings. |
| Usability and stability | ≥90% distinguish stale, arrived and unconfirmed. ≥99.5% crash-free sessions. Verify all critical flows in three languages with screen reader and enlarged text. |
| Product and operations | Agree repeat-use and cost thresholds before recruitment. Review pilot retention, voluntary sharing, complaints, vendor bills, staffing, legal review, Play disclosures and approval. Record decision and unresolved risks. |

**Release rule** — A privacy failure blocks expansion. A failed optional background feature stays disabled. A failed core alert or recovery gate keeps the build in controlled testing. Rahul signs the public release decision against the evidence.
