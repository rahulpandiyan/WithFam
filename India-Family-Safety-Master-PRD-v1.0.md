# INDIA FAMILY SAFETY PLATFORM
## Master Product Requirements Document (PRD) • v1.0
**Working title:** Reach Safely (not final brand; trademark/domain clearance pending)  
**Prepared for:** Rahul, Founder / Product Owner  
**Date:** 25 December 2026 (IST)  
**Status:** Proposed — pre-validation and pre-development  
**Platforms:** Android first; iOS after validation and store-policy review; optional guest web later  
**Market:** India; Bengaluru adult-household pilot  
**Confidential product planning document**

> Product promise: Stay connected on your terms. Know what has actually been confirmed, and what has not. A private communication and location-sharing companion, not an emergency dispatch provider, medical device, crime prevention guarantee or employee/child surveillance application.

## Document control
| Field | Decision |
|---|---|
| Product owner | Rahul |
| Primary audience | Consenting adults, particularly regular commuters and their adult family members |
| Primary deliverable | Android prototype → controlled adult pilot → gated public Android release |
| MVP definition | Mutual consent, status-only check-ins, owner-initiated live/temporary sharing, saved places, journey/arrival confirmation, manual SOS to trusted contacts, delivery state, location health, privacy controls |
| Excludes from MVP | Child accounts, automatic crash/fall detection, voice/audio monitoring, hardware, dispatch integration, public route safety predictions, advertising based on location, covert tracking, employer monitoring |
| Success decision | Reliability, consent/security, store approval, actual repeat usage and sustainable unit economics |
| Dependencies | Platform permissions, device/network availability, approved maps/push vendors, legal review, security testing, staffed support appropriate for launch |
| Source documents | Phase 1 Market/Product Research and Phase 2 Academic Research/Engineering Plan (see section 16 for exact links). This PRD supersedes conflicting proposed requirements, not source evidence. |
| Change control | Each new feature has ID, owner, priority, acceptance criteria, privacy impact, cost impact and approval. Freeze P0 scope before pilot; investigate P1/P2 independently. |

## 1. Executive summary and decision

### Problem
Indian adults often need to reassure relatives during commutes and travel. Existing sharing products may require checking a map repeatedly, may become unreliable when a phone is offline or background-restricted, and can unintentionally create expectations of permanent monitoring. Ordinary messaging works for single updates, but a missed check-in can create ambiguity. The core product question is: can we communicate confirmed arrivals and meaningful status updates reliably while giving the person sharing explicit control?

### Opportunity and competitor reality
Life360 reported ~107.7 million global monthly active users and 3.4 million Paying Circles in Q3 2026; those counts have different denominators. The global category is significant, but these figures do not quantify Indian paying demand. Statcounter reports Android at 94.75% of India mobile OS web traffic in November 2026; web usage is not an installed-base census. Traxl is already an India-built direct competitor with an advertised ₹100/month or ₹999/year family plan. Google Maps and WhatsApp are powerful free substitutes. [M1–M6]

**Strategic choice:** Refuse to compete on infinite feature lists or lower prices alone. Compete on a status-first voluntary experience, measured reliability on Indian Android handsets, affordable pricing, original approachable UI, local languages, useful support, and privacy-preserving architecture. These are planned differentiators, not tested superiority claims.

### Non-negotiable principles
1. Person sharing is owner of every explicit grant. Family admin can manage group membership but cannot enable location permissions, change another member's precision, see past history or override privacy.
2. Never translate silence, stale coordinates, a missed deadline or a notification acknowledgement into certainty that a person is safe or in danger.
3. Core safety, privacy, blocking, deletion and manual SOS are always available without paid upgrade. Offline or denied permissions show honest limits.
4. Keep precise data off backend where not needed. No sale of location, personalized location ads, permanent history by default, hidden tracking, public people search, or third-party SDK surveillance.
5. Build the hardest reliability and security features before polishing nonessential UI. Do not promise live updates when the OS, connection or phone prevents them.
6. Original design, branding, code and data. No Life360 UI/assets, copied code or assumptions about intellectual-property clearance.

## 2. Target users, jobs and research hypotheses

| Persona | Job | Friction | Desired behavior |
|---|---|---|---|
| Adult daily commuter/student | Reassure people during trip, privately | Repeated calls; battery load; pressure to share continuously | Start trip before leaving, share status only, automatic expiry |
| Working adult/late shift | Let selected trusted contacts know arrival | Unclear missed check-in, network drop | Arrival or unconfirmed status, acknowledgement |
| Adult family contact | Know whether intended arrival is confirmed | Old map pin, unnecessary notifications | Receive meaningful status, see update age, call if concerned |
| Independent older adult | Share a check-in with minimal effort | Small text, complex permissions, jargon | Large “I'm OK” button, language choice, optional routine |
| Travelling friends | Share temporary progress | Installing permanent tracking unnecessary | P1 time-limited guest link, revocation |
| Children / guardian / fleet | Different regulatory and coercion risks | Consent and legal requirements | Explicitly excluded until dedicated study and approved design |

Hypotheses to test: H1 people prefer status-only for recurring journeys; H2 reliability/transparent stale states improve trust; H3 at least one adult contact accepts invitations; H4 families will voluntarily repeat use; H5 a paid convenience plan can cover both free and paying users' costs. No market-size or conversion assumptions shall be represented as measured outcomes.

### Research before launch
- Interview 30–50 adults across commuter and recipient roles using recent actual behavior: latest missed arrival, calls, app permissions, battery, language and willingness to pay. Diverse age, device/vendor, income and travel patterns, without collecting home addresses or requiring risky scenarios.
- 150–300 optional survey responses; pilot 30–50 consenting adult households (2–4 weeks). Sample objectives, not statistical representation of India.
- Code 100–200 public recent reviews per direct competitor by star band and recency; capture anonymized theme counts and denominator, respect store terms. This phase's actual review is qualitative only: public Life360 reviews mention stale/wrong positions, arrival/leave errors and power-saving friction; its official docs confirm connection/permissions and battery issues can interfere. [M4,M5] Do not infer incidence or India-specific prevalence from this small sample.
- Install Life360 and Traxl legally on consenting test devices; compare same route, permissions and sharing mode, checkout and language support; no copied UI. Verify what features work in India. Record failure/stale rates, battery, alerts, price and accessibility. No comparative marketing until replicated independent tests.

## 3. Competitive and technical gap analysis

| Competitor | Documented coverage | Gap/opportunity, not claimed unique |
|---|---|---|
| Life360 | Live map, circles, arrival/leave/no-show alerts, history, battery, approximate Bubbles, temporary links, SOS, conditional crash detection, hardware. Paid entitlements vary by country. | Indian regional UX (India iOS listed no major Indian languages in original review), clearer stale/permission states, personal precision control, narrower history scope; India absent from documented dispatch market list. |
| Traxl | India-built, map, SOS, place alerts, offline routes, freshness, group trips, browser links, multiple platforms, ₹100/mo plan. | Compete with demonstrably better status-only journey experience, diagnostics and privacy, not identical baseline features or a cheaper clone. |
| Google Maps | Free live sharing, trip progress and arrival/departure alerts | Integrated mutual consent and acknowledgement plus safety status; verify need beyond Maps. |
| WhatsApp / Glympse | Familiar temporary location sharing and communication | Recurring journeys, optional reminders, permission health, structured unconfirmed/ack states. |
| Findmykids / iSharing / Familonet | Family location and place notifications | Focus on adult autonomy, not child surveillance. |
| My Safetipin | India public-space safety information, audits and assistance resources | Possible licensed directory collaboration; do not claim ability to predict crime or guarantee safe routes. |
| JioLocate / MapmyIndia | Carrier/locational services; some provider claims on non-app tracking | Potential consent-based future partnership; no access to carrier location APIs assumed. |

Source: original research report and Life360/Traxl/Google/official product docs [M1–M9]. Distinguish confirmed docs, qualitative reported issues and hypotheses. Original review indicates Life360 iOS India ₹299 Premium/₹499 Gold purchase entries; billing term, country-specific features and Android checkout unverified. Don't market those as monthly prices or all US features as India availability.

### Product gap → actionable implementation
| Problem | Options | Selected solution | What proves it |
|---|---|---|---|
| Battery drain | Constant GPS; fixed interval; native geofence; activity adaptive | OS fused provider, mode-based sampling + transitions, local events, batch upload | Paired power/accuracy trials |
| Wrong pin / city canyon | Raw points; smoothing; Kalman; raw GNSS/PDR | Validate timestamps, accuracy and outliers; uncertainty-first UI. Kalman research only after baseline | Ground truth error & calibration |
| False arrival | Radius crossing; dwell; accuracy hysteresis; local vs cloud | Native trigger + quality-aware local dwell, server deadline; not blindly confirm | Labelled trip test |
| Weak network | Live stream only; encrypted store-forward; SMS; mesh | HTTPS retry + bounded queue; show stale; user call/SMS composer; optional vendor SMS later | Outage and replay tests |
| User cannot operate app | Always precise map; status-only; multilingual guided UI | Status-first, per-recipient sharing, large tap targets and permissions help | Comprehension, activation and retention |
| Privacy / misuse | Group admin controls; granular consent; E2EE | Owner grants + local status event; secure minimal cache. E2EE R&D, no unverified claim | Threat-model and revoke tests |
| SOS missed | Push only; retry/orchestrate; human ack; dispatch | Outbox, recipient state and retries within TTL; human ack, official dialer. No automatic dispatch | Controlled drills, report misses |
| Expensive maps | Geocode every point; on-demand geocode; licensed tiles | Native Maps SDK, raw device GPS, user-named places, throttle optional API calls | API metrics and bill verification |
| Costly database | Store all sensor samples; latest state only; short history | Latest snapshot + authorized short retained history, batch writes, no raw status-only | Load/retention tests |
| Abuse from false positives | Trigger all anomalies; AI classifier; user check-in | Conservative arrival rules and explicit manual SOS; incident detection deferred | Measured false alerts and user trust |

## 4. Scope and release sequence

| Priority | Release | Scope |
|---|---|---|
| P0 | R0 internal prototype | Consent model, Android location health, sensor/adaptive prototype, encrypted queue, ingest/quality/replay, map/status demo using synthetic/test-account data |
| P0 | R1 invite-only pilot | Auth, adult groups, grants, status-only, temporary live mode, balanced live (only if platform approval and battery/accuracy gates), saved places, trips, arrivals, manual SOS/ack, offline recovery, languages, support & account deletion |
| P0 | R2 public MVP | Pilot P0 hardened, observability/on-call, operational runbooks, store approval, review of legal terms and threat tests, cost guardrails |
| P1 | R3 enhancement | iOS parity subject to review; more languages, paid convenience, guest links, multiple circles, richer elderly UI, optional longer history, user-defined routines, ETA where licensed and tested |
| P2 | R&D | Transport classification, map matching, raw GNSS/PDR, motorcycle crash/fall candidate detection, private proximity cryptography, consented carrier/roadside/wearable partnership |
| Excluded | All initial releases | covert monitoring, phone-number tracking, remote permissions, invisible install/recording, employee monitoring, automatic 112 dispatch, safety scores by neighborhood or person, medical/fall guarantee, custom hardware, public coordinates, persistent surveillance of minors |

R1 scope conditional on actual proof of concept and approved distribution. If balanced persistent background mode fails tests or policy review, launch only user-started journeys and manual check-ins; describe limitation transparently. No attempt to bypass OS rules, store policy or user settings.

## 5. UX information architecture and detailed workflows

### 5.1 Screens
- **Welcome / Learn:** choose English, Kannada or Hindi; meaningful product purpose/limitations; age eligibility; sign in. No blanket permission requests.
- **Home:** circle switcher if available + last confirmed status, intended arrival, age/source; own mode visible; primary actions Start Journey, I'm OK, Emergency Contacts. Never display a generic green “safe” inferred from location alone.
- **Map:** optional navigation tab; authorized pins, accuracy radius/approximate area, update time; no pin for status-only user. Last-known pins visually distinct, labels not color-only; show no map if no permission/network. Avoid map calls on home.
- **Journey:** select user-provided destination or saved place, duration/deadline, grace period, contacts, precision and one-time consent; explicitly display who can see. Start before departure, auto-expire; extend only by traveller.
- **Activity/Alerts:** arrival/check-in/unconfirmed/SOS state, who acknowledged if authorized; notification settings for routine notices. Do not expose canceled/paused privacy details to unrelated members.
- **Family:** verified invite/accept, visible members and sharing grants, request sharing (owner may ignore), revoke, block, leave.
- **Places:** owner defines or accepts zone/label (e.g. Home). No viewer-created arbitrary location queries against subject.
- **Location Health:** owner-only diagnostics, settings links, permission/battery/connectivity, last captured and uploaded, stale threshold, demo check; explain no ability to tell if person/phone is safe from silence.
- **Privacy:** mode, viewer, time scope, grants, session/device management, delete/export, report/block, consent logs. Provide non-judgmental language and easy access, not hidden behind premium.
- **SOS:** deliberate press with accessible confirmation/cancel where safe, selected trusted contacts, local state/server state/contact receipt or acknowledgement, call official emergency service. Practice mode clearly separate. No auto-contact unknown recipients.
- **Help:** support, device guides, service status, safety limitations, legal/privacy, 112 dial option and official resources. No fake 24x7 helpline.
- **Settings:** language, accessibility, quiet hours for routine noncritical alerts, retention opt-in, subscriptions later.

Original visual system: calm neutral surfaces, high-contrast typography, restrained semantic colors + labels/icons, spacious accessible touch targets, clear information order, scalable typography, dark/light modes, map focus optional. Distinct from Life360. No ranking family members, punitive streaks, “unsafe person” labels, public heatmaps or excessive alerts. Use local language labels reviewed by native speakers, TalkBack, dynamic text, keyboard navigation for optional web, contrast and reduced motion. Do not depend on icon alone. No use of phone while riding/driving; prep before departure and use when safely stopped.

### 5.2 User procedures — how to use product correctly
**Setup:** install → verify identity → choose minimum permissions relevant to chosen feature → create/accept trusted group → individually grant sharing → review who sees what → practice check-in/SOS (simulated) → check health. Contacts must accept receipt role separately; avoid bulk address book access. If they decline no monitoring occurs.
**Daily:** use I'm OK or start a planned journey. Choose expected arrival/deadline and contacts before travelling; choose precise/approximate/status-only. Check the app and update deadline only when stationary/safe. Arrive via quality-gated detection or tap confirmation. Trip ends and revokes trip-specific grant. If app reports offline/delayed, do not treat it as evidence of harm.
**Recipient:** see confirmed arrival vs last known vs unconfirmed, with source/time. If overdue, use judgement and contact person when appropriate. Acknowledging SOS means taking notice, not resolving emergency. If immediate emergency, call 112 or local appropriate service directly; app isn't a substitute.
**SOS:** user initiates; app attempts server and approved contacts, displays delivery evidence; separate dialer; if offline show pending/not sent and user can open dialer or SMS composer if network supports. Avoid instructing user to wait for app. In practice mode no real emergency alerts.
**Privacy:** lower precision, pause, revoke, leave/block, view current connections, delete. No other group member can reverse it. If phone unavailable, authenticated web account/security support can disable server sessions in future; P0 provide re-authenticated account recovery/revoke device from supported client. Previously seen information/screenshots cannot be recalled.
**Device change:** authenticate, explicitly re-consent to device/location setup; remove old device; stop old refresh tokens and queues. No phone number guessing or availability disclosure.
**Senior-friendly procedure:** optional large check-in, preferred language, simple tutorial with trusted person, no medical inference. If missed check-in, mark unconfirmed not emergency; reminder frequency controlled by subject. Later caregiver-specific flow with autonomy review.

### 5.3 Data disclosure matrix (each row is subject-controlled)
| Mode | Device sampling | What recipient can see | Backend data | expiry |
|---|---|---|---|---|
| Off | none for feature | neutral not sharing | grant/revoke event only | until owner opts in again |
| Status-only | manual, or allowed local place/journey sensing | approved place label and confirmation/time only | semantic event, no routine raw GPS | grant/plan expiry |
| Approximate | as permitted | coarse region, time, explicit intentional precision | coarse region only for this mode; on-device coarsening | selected expiry |
| Balanced live | background according to permitted profile | precise coordinates/time/accuracy if explicitly granted | latest and optional short history | time-limited renewable owner grant |
| Active journey | perceptible permitted session | subject-chosen mode, progress | mode-limited event/state | arrival/cancel/deadline+bounded grace |
| Manual SOS | optional permitted current or last saved observation | explicit emergency grant details, age; no new recipients | alert and permitted location minimal | bounded alert lifetime |

When overlapping grants have different precision, minimize collection to only needed and route payload to the specific authorized viewer; don't reuse raw point from a precise grant for an approximate/status-only viewer. If owner stops exact sharing but approximate remains, purge exact upload queue/cache per policy. Coarse region ≠ anonymity. No “precision override for emergencies” without user explicit consent. Status-only event itself may reveal where/when so owner must choose place label and recipients. Do not expose sensitive locations via push or support dashboard.

## 6. Functional requirements and acceptance criteria
Priority P0 = pilot/public MVP gate; P1=after validation; P2=research/partner. Each requirement has observable behavior. All P0 testable with mock data or consenting adults, not dangerous scenarios.

| ID | Priority | Requirement | Acceptance criteria |
|---|---|---|---|
| FR-01 | P0 | Authentication via managed OIDC/email verified sign-in; optional verified phone later | Session created, no account enumeration via UI/API, generic recovery, rate limit; revoking device invalidates refresh and future requests. |
| FR-02 | P0 | Adult eligibility and consent notice | Age eligibility and versioned purpose notice accepted before enrollment; no under-18 accounts in pilot; easy withhold/withdraw. Age assurance plan reviewed before rollout; no blanket Aadhaar collection. |
| FR-03 | P0 | Group creation, invite and acceptance | Expiring high-entropy one-use invite with intended scope; joining does not grant location; revoked/expired/guessed invite fails; no phone-number search. |
| FR-04 | P0 | Explicit individual sharing grants | Viewer + granularity + purpose + expiry; admin cannot grant another's access; default off; timestamps and effective audience visible to owner. |
| FR-05 | P0 | Pause/revoke/block/leave | Immediate local stop for locally initiated revoke; server denies subsequent reads/subscriptions once confirmed, closes active streams; clear cached authorized data best-effort; offline revocation status honest. |
| FR-06 | P0 | Manual check-in | Share user-confirmed status/time only with approved contacts; optional approved place label; works with location off; retries deduped; no implied independent location proof. |
| FR-07 | P0 | Status-only geofence | Local device evaluates owner-approved place; no routine GPS data transmitted; only eligible event/time/confidence label; stale/uncertain cannot auto-confirm. |
| FR-08 | P0 | Owner-initiated live and temporary sharing | Visible active sharing, clear time limit, no access beyond owner-granted scope, pause accessible; background mode enabled only when reviewed/approved. |
| FR-09 | P0 | Approximate sharing | Coarsen on device, send stable coarse region, not raw exact data for approximate-only mode; no viewer-defined arbitrary geofence probing. |
| FR-10 | P0 | Map/status views | Freshness, sensor accuracy and privacy granularity separately; status-only no map pin; unknown/sharing off distinct; stale old marker never labeled real time. |
| FR-11 | P0 | Location permission/health | Foreground/background/precise/approximate, OS limitations, connection, last captured/uploaded; action opens actual OS settings; no repeated coercive prompts or unsupported OEM bypass. |
| FR-12 | P0 | Adaptive profile | Requested sampling rates change by owner mode, motion, energy and proximity; permission/grant limits enforced; unknown mode conservative. No guaranteed intervals. |
| FR-13 | P0 | Quality validation | Validate coordinates/sequence/time/accuracy, quarantine anomalous or late points; no fake current interpolation; server latest not overwritten by older observation. |
| FR-14 | P0 | Offline queue | Encrypted, bounded, TTL & grant-version aware; batch ack/retry; reconnection uploads historical events only if still authorized; expired/revoked drop. |
| FR-15 | P0 | Saved places | Subject creates/approves label, center, radius, recipients; overlap/dwell handled; delete disables related rules. No admin silent creation. |
| FR-16 | P0 | Arrival/departure rule engine | Accuracy + dwell + hysteresis; dedupe by place/rule cycle; manual confirmation separately labeled; offline delayed event not current alert. |
| FR-17 | P0 | Planned journey | Select place/deadline/grace/mode/recipients; one explicit active journey; owner can extend/cancel; end revokes trip grants independent of general grants. |
| FR-18 | P0 | Unconfirmed arrival | Server deadline works if phone offline; notify traveller where possible, then approved contacts after grace; no emergency inference; offline reason shown only with authorization. |
| FR-19 | P0 | Journey history | User sees own summary; recipients see only approved trip-scoped events; new member has no retroactive access. Default raw history off except latest permitted snapshot. |
| FR-20 | P0 | Manual SOS | Explicit practice/real action, selected contacts, optional authorized location & age; no location permission needed to request help; network failure states truthful; no 112 backend dispatch. |
| FR-21 | P0 | Alert delivery/ack | Separate local, server, provider accepted, receipt evidence, human ack and failure/expiry; outbox idempotent; cancel/update not claim unseen notifications withdrawn. |
| FR-22 | P0 | Emergency call action | Open system dialer for 112, user initiates call; allow user-initiated contact call/SMS composer, not auto-SMS permissions; offline limitations shown; no testing through real emergency call. |
| FR-23 | P0 | Battery/status (optional) | Owner opts in to coarse battery state, no battery-dead inference from no updates; timestamp; no broadcast of private settings by default. |
| FR-24 | P0 | Notifications | Routine configurable quiet hours, required urgent user-visible alerts subject to permission, no raw coordinates in generic push, authenticate to fetch alert details. |
| FR-25 | P0 | Localization/accessibility | English/Kannada/Hindi core flows; native speaker review; TalkBack, dynamic type, high contrast, large targets, separate error states, no dependency on color. |
| FR-26 | P0 | Account/device/security management | List and revoke sessions/devices, rotate refresh tokens, explicit consent on new device; no raw data in push/logs/backups. |
| FR-27 | P0 | Privacy export/deletion/grievance | Own data export with reauth, no other user's trace; both in-app and required web deletion; publish retention & lifecycle; deletion confirmation and auditable purge. |
| FR-28 | P0 | Abuse reporting and support | Report/block without approval; no exposed real-time location to support staff; support sees sanitized diagnostics only unless narrowly authorized; abuse escalations documented. |
| FR-29 | P0 | Admin operational console | Authenticated staff MFA/RBAC, aggregate health/cohorts, incident flags, redacted logs; no normal staff member live-map lookup. Audited elevation only if legally appropriate. |
| FR-30 | P0 | Data lifecycle | Short retention, purge expired grants and nonneeded events/caches; delete jobs verified; backup restoration reapplies tombstones; policy exceptions separately scoped. |
| FR-31 | P0 | Service status / practice | Test notification clearly marked and no actual responders; status page, practice flow, degraded mode help; no claim monitoring staff or emergency rescue. |
| FR-32 | P0 | Store/privacy policy | App disclosure before OS prompt, relevant background declaration, Data Safety/Privacy labels, account deletion path, platform compliance review before publish. |
| FR-33 | P1 | Paid subscription | Free safety core unchanged; store-compliant purchase/restore/cancel, entitlement server verification, family owner sponsors convenience plan; transparent price including checkout terms. |
| FR-34 | P1 | Guest link for user-initiated trip | High-entropy, short expiry, revocable, no indexing/analytics, minimal location scope, recipient authentication if higher risk; no persistent family map public links. |
| FR-35 | P1 | Advanced senior mode | Owner opt-in scheduled prompts, one-tap response, optional localized audio playback if requested; no medical conclusions. |
| FR-36 | P1 | Multiple groups and optional extended history | Scope checked per group, retention opt-in, ability to export/delete; no retroactive sharing after join. |
| FR-37 | P1 | iOS | Core Location wrapper and APNs, same grant semantics; Apple review for location/emergency-service constraints, legal review; no assumed background parity. |
| FR-38 | P2 | Crash/fall candidate research | Offline labelled data, subject-approved normal journey collection only, no dangerous test, expert validation; no automated live emergency dispatch or medical claims. |
| FR-39 | P2 | Better route visualization / transport mode | Map matching on historical permitted points only; label derived, don't use for SOS/arrival decision; validate bike/metro context. |
| FR-40 | P2 | External partnerships | Contracted, licensed providers with data minimization and response SLA; no partner integration claims before authorization. |

## 7. Research translation — evidence and algorithm decisions

Narrative review, not clinical evidence or validated product. See academic report for 25 reviewed study families and 35 references, methods and constraints. Selected traceability:

| Study/source | Finding in original context | Requirement / experiment |
|---|---|---|
| RAPS, Paek et al., MobiSys 2010 [A1] | >3.8x lifetime vs always-GPS on historical Nokia N95 prototype | FR-12 adaptive vs fixed; do not quote on modern devices |
| a-Loc, MobiSys 2010 [A2] and LAB abstraction [A3] | Context-dependent energy, latency and accuracy tradeoffs | Explicit mode-specific requirements, profile A/B |
| Sensor-fused geofencing, Nakagawa et al. 2014 [A4] | 79% fewer fixes vs historical baseline, reported detection delay ≤3 min in study | FR-16 native trigger + quality/dwell/hysteresis; quantify modern cost |
| On-device stay points, 2016 [A5]; batch operations 2024 [A6] | Local processing and grouping network work may save energy | FR-07,14 semantic events + outbox batches |
| Urban GNSS multipath, 2023 [A7]; robust GNSS/PDR fusion, 2026 [A8] | Urban signals degraded; in specific outdoor study 4.43m GNSS vs 3.28m fused RMSE | FR-13 uncertainty baseline; PDR/Kalman R&D only, no submeter claims |
| HMM map matching, Newson/Krumm [A9] | Infer likely road path from noisy traces | FR-39 optional retrospective map presentation |
| WreckWatch and two-wheeler fusion abstracts [A10,A11] | Multiple sensors/context help reject false alarms in evaluated settings | FR-38 research only; report rare-event burden, recall, real prevalence; no marketing 97.6% accuracy |
| Unique in Crowd (2013) [A12] and geo-indistinguishability [A13] | Mobility traces re-identifiable; formal approximate privacy | FR-04,07,09,27 data minimization, not assume coarse anonymity |
| Life360 forensic paper (older v21.9.0) [A14] | Sensitive artifacts recovered in historic app/device tests | FR-14,26,30 cache/log security, not finding against current app |
| 2026 Belgian youth tracking study [A15] | Boundaries over who/when/why matter (147 teens, 21 groups) | Adult status-only, per-recipient/time scope. Not India adult adoption evidence |
| Safetipin India ICTD 2022 [A16], safety-app content analysis [A17] | Safety tools can shift burden/surveillance, prevention efficacy not proven | No fear-based map, no default continuous monitoring or guarantee |
| Elder GPS alarms systematic review [A18] | Insufficient clinical efficacy evidence | FR-35 supportive check-ins only; no health status inference |
| Warning trust study [A19] | False alarms harmed trust in field experiments | FR-16,18,21 measure false alerts, actionable uncertainty, ack |
| Medhi et al. India-including usability [A20] | Text-heavy UI barriers for novice/low-literacy users | FR-25 localization and comprehension test |
| USENIX automation abuse [A21] | Automated tools may enable abuse | FR-04,05,15,28 subject-controlled rules and safety threat model |

## 8. Technical design record (recommended alternatives, rationale, exit criteria)

### ADR-01 Native Android vs Flutter/React Native
Select Kotlin + Jetpack Compose, native location/permission/FGS/WorkManager/Keystore and instrumented tests. Flutter or React Native reduces shared UI work but still needs platform-specific location bridges and permission testing; do not use cross-platform bridge to bypass OS. Rahul has Kotlin experience and learning Spring Boot; native Android priority. Minimum SDK proposed 26 subject to market/device tests; target/compile SDK comply with Play requirements at submission, not a frozen old number. Target adaptive UI. iOS SwiftUI/Core Location/APNs later, platform-specific behavior; not claim parity without test.

### ADR-02 Location source and scheduler
FusedLocationProviderClient on GMS phones; Activity Recognition transitions only if opted in and valuable; standard Android LocationManager fallback for supported non-GMS research (push limitation; pilot exclude devices without validated push). Native geofencing on allowed background permission; FGS for explicit perceptible journey use within OS rules. WorkManager only eventual queued upload/backoff (periodic min interval and OS deferral), never realtime loop. Doze/app standby/background start restrictions and OEM battery killers cannot safely be bypassed. No persistent wake lock or autostart trick; owner-facing device guide, settings action, no coercive battery disable. [T1–T7]

### ADR-03 Map providers and licensed data
| Provider | Fit / tradeoff | Decision |
|---|---|---|
| Google Maps SDK/Places/Routes | Eligible India native SDK currently $0; geocoding/routing billable by SKU; good familiar ecosystem (coverage benchmark pending) | Default MVP renderer; no geocode per point; restrict keys/quotas and comply with attribution/content caching |
| Mappls | Native Android SDK, India mapping + APIs; request written pricing & terms, verify Bengaluru addresses and tier-2 coverage | Parallel benchmark and commercial quote; no assumption free |
| Mapbox | Mobile SDK usage billed by MAU/tier, map customization/offline terms | Alternative if UX/offline licensing justifies cost |
| HERE | Commercial location stack; request pricing, evaluate India modes/coverage & agreement | Optional shortlist, no quote verified |
| MapLibre + licensed tiles | Open rendering library, tile/geocoder/route data separate; self-host operations & licensing | Later exit path if volume/cost needs; no abusing public OSM tile server; no offline prefetch against provider policy |

Google Indian tariff: native Maps SDK (India) $0 listed, Geocoding (India) 70k free monthly requests then $1.50/1k through 5m eligible events; other SKU tiers differ. API billing changes and eligibility apply. Device GPS coordinates do not require a Maps geolocation API. Label user-named zones; geocode sparingly on deliberate user action, use only permitted cached fields/TTLs (e.g. Places IDs exception, not all data). Restrict provider keys by signing cert/app, APIs and quota; server-only keys never in app; quotas and alerts with fallback text place names. [T8–T13] Evaluate 30–50 representative user-provided public places including Kannada/Hindi, local road/metro/bike path cases, latency, false address selection, cost per active user, terms and data storage. Avoid turning ETA into safety signal.

### ADR-04 Backend and database
Spring Boot modular monolith with Spring Security/OIDC token validation, PostgreSQL + PostGIS spatial queries, Flyway migrations, JDBC/JPA selectively, transactional outbox. Use PostGIS geography(Point,4326), ST_DWithin in meters, GiST where useful [T14], UTC timestamptz, partition location history only when needed. Latest state table per subject/grant scope, no history for status-only. Redis optional for auth-safe latest cache, limits and distributed pubsub, not authoritative consent/state. Start simple, managed PostgreSQL backup; use SSE/WebSocket for foreground active views only. REST baseline + polling fallback (bounded backoff); no background persistent sockets for everyone. Async notification worker may be separate process of same codebase when load demands.

| Alternative | Strength | Limit / decision |
|---|---|---|
| Firebase Firestore/Realtime Database + Functions | Rapid prototyping, offline, live listeners | Reads/writes/indexes/listener fanout billed, security rules complex for per-viewer/private history/spatial access; FCM no-cost but not full backend. Prototype comparator, not default. |
| Supabase PostgreSQL/Auth/Realtime | Fast auth/DB, SQL/PostGIS, managed option | Realtime per message/connections, RLS and server-authority model still necessary. Pro database-only example $25/mo before overage. Viable early alternate. |
| AWS EC2/Lightsail + RDS | Control, mature DB, India region where available; measured cost basis | More operations; pilot simple single-host API + managed DB and backups; public release redundancy, health checks and tested restore. |
| Microservices/Kafka/Kubernetes | Scale/team isolation | Premature complexity; add queue/stream/cache/partition only on measured bottleneck; no migration until evidence. |

Provider documentation [T15–T19]. Choose managed auth initially (OIDC provider or approved Firebase Auth, verify identity provider/phone OTP cost & reservation). Mobile obtains short-lived ID/access token, backend validates issuer/audience/signature and own session/revocation/grants. Email/federated verified sign-in first; phone OTP optional with rate limits and verified DLT/vendor compliance. Don't build custom password/OTP crypto.

### ADR-05 Delivery & fallback
FCM/APNs user-visible push, event TTL, server outbox and receipt/ack; normal-priority routine, high-priority time sensitive genuine alerts only. No guarantee or use high priority for continuous polling. FCM send is provider acceptance, not arrival or viewed. Device receipt only on explicit supported evidence. SMS fallback options: user opens standard SMS composer with chosen recipient and minimized message, no READ_SMS/SEND_SMS/CALL_LOG. Server SMS through approved Indian provider after pricing, template/header/consent/DLT review, opt-in recipients, expiry/dedupe; no raw precise coordinates in SMS by default. Phone network and sender server connection still required. Local dialer 112 user-initiated; ERSS official app/service separate. Bluetooth/mesh requires peers, permissions, secure pairing and infrastructure; do not broadcast sensitive locations or rely as rescue. Satellite/carrier API unavailable to ordinary app without supported devices/provider agreements: not MVP. [T20–T23]

## 9. System architecture and data flows

```mermaid
flowchart LR
  O[Owner Android app] --> C[Consent and mode controller]
  C --> Q[Location quality and local arrival rules]
  Q --> L[Encrypted bounded queue]
  L --> I[HTTPS idempotent ingest]
  I --> A[Auth and grant checks]
  A --> D[(PostgreSQL / PostGIS)]
  D --> S[Trip and alert scheduler]
  S --> B[Transactional outbox]
  B --> N[FCM notification provider]
  D --> V[Authorized view API / stream]
  V --> R[Trusted contact app]
  N --> R
  R --> K[Receipt and explicit acknowledgement]
  K --> A
```

**High-level data flow:** client verifies local grant → receives permitted observation → checks monotonic age, quality, privacy scope → status-only evaluates locally and yields semantic event; coarse mode coarsens first; precise mode creates authorized point → durable bounded queue → authenticated HTTPS ingest with idempotency and per-event result → transactional grant/retention checks → latest state only if observation newer and eligible → outbox/deduped notifications / authorized active-view stream. On reconnect historical data stays historical; expired/stale alerts not resent as current. Server scheduler independently records deadline, but cannot remotely activate GPS. Mobile UI no hardcoded “safe.”

### Module ownership
Android modules: app-shell/auth, consent, location-health, location-provider, profile-policy, quality (pure Kotlin), rules (pure Kotlin), trip, queue/sync, notification, privacy, map, locale/accessibility, diagnostics/test. Backend modules: identity/device, circle/invite, authorization/grant, ingest, state/latest, places/trip, alert/scheduler, outbox, notifications, retention/export, telemetry/support/billing. Boundaries enforce no domain service fetching location without authorizer. Feature flags default deny and never expand grants. Infrastructure dev/staging/prod separated; test with synthetic or approved traces only.

### Suggested data model (implementation schema)
| Table | Essential fields and constraints |
|---|---|
| users | uuid, auth_subject unique, preferred_language, eligibility, created_at, status; avoid unnecessary DOB/phone |
| devices / sessions | id, user_id, device_epoch, token_hash/issuer linkage, push token encrypted, approved_at,last_seen,revoked_at |
| circles / memberships | circle_id, user_id, role, accepted_at, withdrawn_at, unique active membership; not authorization alone |
| invitations | hashed secret, issuer, target optional, scope, expires_at, consumed/revoked; no raw invite logging |
| sharing_grants | grant_id, owner_id, viewer_id or explicit audience snapshot, precision/mode,purpose,valid_from,valid_until,revoked_at,version; default off |
| places / place_rules | owner_id, center geography, r_inner/r_outer, label, version/consent, recipient grant, dwell policy; owner authorized only |
| trips | trip_id, owner, place_id/snapshot, start, target/deadline, grace, mode, grant version, state, evidence type and time |
| events | event_id, device_id, epoch, seq, observation_at, server_received_at, event_type, grant/version, privacy granularity, quality, expires_at, idempotency unique(device,epoch,seq); raw point optional, scope-specific |
| latest_state | subject + grant/scope, event reference, observation_at, receipt_at, freshness, accuracy/region label; update atomically newer events only |
| authorized_history | optional raw history partition/TTL per grant; own access, viewer access constrained by event time and active grant; no retroactivity |
| alerts | id, subject, type, created_at, expires_at, event/trip, authorized scope, status, cancellation version |
| alert_recipients/outbox | alert_id+recipient+channel unique, provider_accept, device_receipt if known, ack_at, attempts, next_try, ttl, state |
| privacy/security_jobs | consent audit, delete/export tombstone, action audit, abuse case metadata, expiry; no routine location in security log |
| entitlements | owner group, platform purchase token encrypted, expiry/tier/status, verification, idempotent webhook; P1 |

All server reads enforce subject owner + valid current grant (scope & observation timestamp), membership, precision, expiry, not blocked; access control is server-side. Revoke transactional before dispatch/read; revalidate stream delivery and worker before sending; invalidation closes streams and caches. Revocation cannot recover screenshots, copied data or unconnected device cache instantly; clear best effort and communicate limitations. Never trust IDs or roles provided by client as ownership. Place rules use source precision and explicit consent; don't evaluate subject against arbitrary viewer place.

### API contract sketch (v1; not final implementation)
| Method/path | Authorization and behavior |
|---|---|
| POST /v1/circles | authenticated create; no location sharing |
| POST /v1/circles/{id}/invites; POST /v1/invites/accept | member creates scoped expiring invite; consume once; no enumeration |
| POST /v1/grants; PATCH /v1/grants/{id}; DELETE /v1/grants/{id} | owner only; version compare; revocation closes access |
| GET /v1/me/grants; GET /v1/me/location-health | owner diagnostics only |
| POST /v1/events/batch | owner/device; per-event grant/version, schema range, replay and purpose validation; return accepted/duplicate/rejected/expired guid |
| GET /v1/circles/{id}/status | viewer; scoped status only; pagination, no unrelated identities/precise data |
| GET /v1/stream | auth, recheck on reconnect and each delivery or short grant lease, no raw unauthorized messages |
| POST /v1/places; PATCH/DELETE /v1/places/{id} | subject owner only |
| POST /v1/trips; PATCH /v1/trips/{id}; POST /v1/trips/{id}/check-in | owner; transitions validated; idempotent |
| POST /v1/alerts/sos | owner-selected approved recipients; unique id, mode/precision, expiry; priority independent of history |
| POST /v1/alerts/{id}/receipt; POST /v1/alerts/{id}/ack | authorized recipient only; receipt and human ack separate |
| GET /v1/me/export; POST /v1/me/deletion | reauth, background job, immediate session/grant disable, expiry-confirmed export link |
| POST /v1/me/block; POST /v1/me/report | subject controls; no leakage to blocked party |

HTTP 401/403 or non-enumerating 404 per endpoint, 409 version mismatch, 422 invalid event, 429 retry-after, 5xx retriable. API docs OpenAPI, contract tests. Batch max e.g. 100 events/64KiB, configured bounded TTL/queue; client jitter/backoff. Do not accept scope changes through event upload. An event UUID and device epoch+seq uniquely identify. Status-only payload example:
```json
{"eventId":"<uuid>","deviceEpoch":"<uuid>","sequence":42,"type":"CHECK_IN","observedAt":"2026-12-25T10:30:00Z","grantId":"<uuid>","grantVersion":2,"tripId":"<uuid>","mode":"STATUS_ONLY","source":"USER_CONFIRMED","quality":"NOT_APPLICABLE"}
```
Deadline events are created by authorized server scheduler, not spoofable arbitrary client claims; client check-in/arrival typed separately. No lat/lon in status-only or unauthorized events. Live payload position includes measured coords, accuracy, observation age, no movement prediction as measured. Server validates client time, stores observation and receipt separately and reconciles clock changes.

## 10. Detailed algorithms and best practices

### 10.1 Adaptive location profiles — P0
Android provider receives requested intervals, not guaranteed sampling. Separate sensor requests, upload, and viewer refresh. Heuristic uncertainty U = reported horizontal accuracy + conservative speed × seconds since fix; use solely as scheduling budget, not bound on actual location. Request new fix on motion transition, destination approach, max age beyond budget, if allowed. No repeated scans against settings. No raw IMU logging or private habitual routes learning in MVP.
| Mode | Request targets | Network target | Notes |
|---|---|---|---|
| Off | none | revoke event | no sharing |
| Status-only | permitted native geofence/motion or manual | semantic only | minimum data |
| Still balanced | 5–15 min or motion trigger; OS may slower | coalesce unchanged points | old location label remains age-accurate |
| Moving balanced | 60–180 s | meaningful movement/age | energy-aware |
| Active shared trip | 15–30 s while user-started and OS permits | latest point, history batch | observable FGS w/ Stop |
| Near approved destination | transient quality request if allowed | dwell candidate | avoid permanent high accuracy |
| Battery/network degraded | conserve, limited retry | pending semantic/urgent first | show limitations |
| Manual SOS | immediate permitted fix attempt / last known; short lifetime | attempt immediately | no promise; not wait indefinitely for fix |

Start with native fused provider, compare fixed 60s vs adaptive. Battery target additional p50 ≤5 percentage points/24h on supported devices in balanced use, report outliers. Never promise based on old papers. Force-stop/reboot/denial/Doze and variants may inhibit updates; require visible re-opening when OS requires. WorkManager for eventual uploads, not scheduling real-time GPS. [T1–T7,A1–A6]

### 10.2 Freshness and quality — P0
Age from elapsed monotonic time (same boot on phone), wall-clock event time + separate server receipt; clock jump/boot epoch fallback mark uncertain. Android getAccuracy is estimated 68%-confidence horizontal radius, NOT true max error [T6]. Keep reported_accuracy, observed_at, received_at, source, clock reliability, precision and freshness separate. Validate legal coordinates, timestamp, grant version, sequence; detect gross speed jump relative to time & error margins, quarantine not forcibly snap. Reject stale for “current” update while allowing authorized historic storage under TTL. Unknown/off and offline cannot infer GPS disabled or battery empty. Viewer thresholds mode-dependent: active trip stale after proposed 120s, balanced after expected profile + tolerance (e.g. 5min moving/20min still), UI shows actual age always. For delayed network, never show as current merely because just received. If no observation, no pin.
Optional P1 Kalman filter on planar coordinate transform with calibrated noise/innovation rejection, labelled estimated UI; never use filtered/snap-only location evidence for arrival/SOS. P2 raw GNSS/PDR drift research. Benchmark known public points, dense streets, station/malls, tunnels; compare reference vs raw, RMSE, p50/p95 error and accuracy calibration; dataset Google Smartphone Decimeter Challenge [A22] not India representative.

### 10.3 Uncertainty-aware geofence — P0
Use native transition as wake hint (latency minutes possible), not definitive presence. For measured distance d to explicitly owner-approved center, reported accuracy a, entry radius ri and exit radius ro>ri: inside candidate if d+a≤ri; outside candidate if d−a≥ro; otherwise uncertain. Example ri=100m, ro=130m, dwell=90s, minimum 2 fresh eligible points, max gap=120s (experiment). No calibrated certainty; correlated noise means repeated points not independent. Gate on quality and freshness, user approval, mode and grant. If no new fix, don't advance dwell; unknown resets candidate. Drive-through/overlap suppression; manual check-in separate label; event ID place/rule/version+transition cycle; departure similarly debounced. Do not invent arrival from a later upload after deadline; reconcile historic record with explicit time. Status-only local evaluation emits semantic events; raw live mode may server verify as allowed (choose one authoritative dedupe path). PostGIS geography units meters [T14]. Test d+a and d−a boundary, duplicate, clock skew, adjacent locations, transition oscillation, tunnels, delayed upload and revocation.

### 10.4 Offline sync — P0
Room is not encryption. Use reviewed encrypted database or encrypted event payload/wrapped key via Android Keystore, backup exclusions, no raw logs. Bounded local queue (e.g. 5k/24h whichever earlier; status events higher retention within purpose; never unbounded), explicit expiry and deletion with grant revocation. If local pause, stop and purge pending affected data immediately, enqueue revocation; disclose pending server revoke until received, server TTL on grants not infinite. Remote revoke server denies instantly, client learns on reconnect and drops queue; cannot guarantee remote offline device stop immediately, no backend disclosure. Prioritize consent revocations and SOS before history; transactional per-event ack; exponential backoff+jitter, retry only retriable. Deduplicate and maintain latest monotonic timestamp; no "teleport" when backlog flushes. Avoid unauthorized replay across a new consent grant. No internet = no remote realtime; carrier calls/SMS also may fail. Fault injection offline 30s/5m/30m, 429/500, DNS, reboot, storage full, token expiry, revoked grants, duplicates/out-of-order, DB outage.

### 10.5 Journey & alert state machine — P0
Trip state: DRAFT → ACTIVE → ARRIVED (location-qualified or user-confirmed), CANCELLED, OVERDUE or EXPIRED. OVERDUE can resolve to ARRIVED/CANCELLED; explicit extension with version guards before scheduler action. Server scheduled deadline with grace triggers unconfirmed status (“Arrival not confirmed by 8:30 PM”), not emergency; notify traveller first where possible, then authorized contacts. Trips expire even if phone offline; grant expiry independent; private status after expiry cannot be retrospectively leaked. Old trip events never modify unrelated active trip. Use UTC schedules converted at UI; DST/timezone safe.

Alert per recipient/channel: LOCAL_CREATED → SERVER_ACCEPTED → PROVIDER_ACCEPTED → DEVICE_RECEIVED (if explicit evidence) → HUMAN_ACKNOWLEDGED; unavailable/failure/expired/canceled separate states with last update and uncertainty. Provider accepted ≠ received; receipt ≠ noticed; acknowledged ≠ help arrived. Make server transactional outbox + unique alert_recipient+channel; retry bounded TTL; cancel/resolve versions, stale updates clearly labeled. If push unsupported, show unsent, available call action, do not force user to wait; don't send repeated routine alerts. Manual SOS should not be silenced by generic routine quiet hours in app (OS settings may still mute). Recipient chooses notification sensitivity. Use FCM high priority only for urgent genuine user-visible notices [T20]. Acknowledged may schedule optional user-controlled follow-up; never auto dispatch. Never test real calls/dispatch.

### 10.6 Incident detection research only — P2
Multiple inertial sensors may distinguish bumps, phone drops and collisions; IEEE 2026 abstract reports precision=.986/recall=.868 on labelled workload [A11], not real-world prevalence proof; two-wheeler mount dataset not ordinary phone in pocket. Start offline rules, then simple models if necessary; accelerometer/gyro orientation-invariant features, motion context, quality flags; avoid always-on raw collection. Split train/test by rider/device/trip/route; holdout independent; assess recall, precision, PR-AUC, false alerts per 1,000 trip hours, subgroup/device, confidence intervals, external expert review. Rare event base-rate matters: 1 real event/10k windows, 90% sensitivity and 99.9% specificity yields ~0.9 true vs ~10 false expected alerts (hypothetical). No deliberate crashes, dangerous riding, phone interaction while moving; existing licensed/simulated or professionally collected data only and ordinary opt-in rides. Auto fall/crash not public until independent review, verified scope and suitable performance/incident protocol; even then only candidate workflow and user consent. No medical claims or direct emergency dispatch.

## 11. Security, privacy and regulatory design

### Threat model and mitigation
| Threat | Control / evidence |
|---|---|
| Malicious/abusive circle member | Self-initiated grants, owner-approved rules, no remote overrides, neutral pause, block/report/leave, scoped audience, expire links; do not expose safety settings to unauthorized others |
| IDOR/BOLA | Server checks every object/stream/export based on authenticated subject, ownership + current grant and event-time range; negative tests for foreign IDs and revoked grant [S1] |
| Stolen session / reset | Verified sign-in, token rotation, reauth for privacy/export/delete, session revoke, rate limits, optional MFA, device UI, no raw secret logging |
| Leaked device/backup/logs | Keystore-wrapped encryption, exclude sensitive local backups, reduced cache, redact crash logs/analytics and generic pushes [S2] |
| Replayed or spoofed point | Idempotency/epoch/sequence, time/range plausibility, optional device attestation as risk signal only; do not claim proof of physical person or defeat rooted/stolen device |
| Rogue staff | SSO/MFA, least privilege, no routine map access, audit elevation, separate ops/support roles and purpose controls; log access events not exact trace |
| Geofence inference | Owner-created approved place and scope, no arbitrary recipient radius/destination querying, limits and coarse region consistency |
| Data leak vendor / map | Processor review, no PII raw points to analytics, provider terms, encryption at rest/transit and least privilege, inventory, secret scanning |
| Alert abuse/DoS | Rate limits abuse-aware per action and recipient, dedupe; don't suppress genuine manual SOS arbitrarily; report/spam controls, monitored quotas and degraded fallback |
| Guest link leak | P1 short expiry, revoke, high entropy, no indexing/analytics or precise history; caution screenshots, authentication where appropriate |
| Notification reveals sensitive position | Opaque ID/minimal generic message; authenticate to fetch; sensitive preview controls |
| Child/employee/partner surveillance | Adults voluntary self-sharing only, no marketing for monitoring others, no unilateral tracking or anti-removal; platform and counsel review |

Use OWASP MASVS, ASVS/API Top 10 [S1,S2]; secure dependencies/SBOM, SAST/DAST, mobile storage tests and independent security review before public release; pen test authz/race, role boundaries, unauthorized data/export/caches/outbox/stream. Encryption at rest+TLS does NOT make app E2EE. Server sees explicitly shared live data; investigate audited E2EE/client-side architecture later if useful. No homegrown cryptography.

### Data inventory and provisional retention
| Data | Default retention/handling |
|---|---|
| identity and group metadata | account lifetime then deletion within published SLA; minimal required fields |
| current precise point | only current latest when exact grant enabled; expire/purge promptly after grant revoke/expiry; cap stale latest 24h; no raw status-only |
| raw route history | OFF default; optional own requested history 48h for pilot if justified; viewer separately authorized; no new circle backfill |
| coarse status/trip history | 7 days owner/authorized recipient scope, user can delete earlier |
| SOS metadata | 7 days subject-initiated event/recipient evidence; precise attached point cap 24–48h if needed and explicit; legal hold exceptional |
| local queue | 24h/size cap and consent expiry; purge affected on revoke |
| telemetry | aggregate, no raw positions/addresses/contact identities; 30–90d operational proposal |
| security logs | counsel-confirmed statutory scope/retention, separate access-controlled India storage; no raw GPS in security logs; CERT-In applicable directions review |
| encrypted backups | rolling proposed 30d max subject to counsel; deleted data not restored to active system, tombstones replay; explain backup residuals |
| deleted account | immediate revoke/disable, removal tasks ≤30d proposed; legally required exceptions explained and minimized |

Retention numbers are proposals to validate against exact obligations and purpose necessity; no legal guarantee. Delete/export own data, not others' exact history. Practice privacy-by-design minimization, withdrawal as easy as consent, accessible notice in chosen language, grievance channel and processor contracts. Include mobile/web deletion per Play [S3]. No personal location used for model training or monetization by default or ad SDK.

### India compliance / App Store gates
- DPDP Act 2023 and notified 2025 Rules. Core provisions including sections 7–10 have 18-month commencement under 13 Nov 2025 Gazette (May 2027 schedule, subject to changed law). Fourth Schedule purpose-limited real-time child safety/protection/security exemption exists; not general authorization or unrestricted history. Initial 18+ adult-only; counsel to review age assurance, safe defaults, consent, data rights, processor agreements, cross-border transfers, retention/security safeguards, incident reporting and lawful requests. India-region hosting preferable for latency/control, not assertion of blanket localization. [L1–L3]
- CERT-In 2022 directions/FAQ: review applicability of specified incident reporting within six hours and required system logs retention/location (incl 180-day rule for covered entities). Isolate security logs without raw GPS; incident response counsel and duty contact. [L4]
- Google Play background location approval requires core functionality, prominent in-app disclosure before request, declaration/demo, minimum scope. Play malware/stalkerware policy prohibits monitoring another individual except strictly permitted parental/enterprise categories; voluntary adults sharing their OWN location must explicitly choose consent and control. Obtain policy review, no monitoring marketing, no isMonitoringTool misclassification, no remote tracking. If not approved, restrict to foreground journey/check-in. [L5,L6]
- FGS restrictions and type/permissions; no SMS/call-log restricted permission unless eligible (not planned). No abuse of exact alarms, accessibility, notification access or overlays to evade controls. Android content and permission onboarding. [T1–T7,L7]
- Apple Review 5.1.5 limits location APIs providing emergency services; design as trusted-contact coordination only, separate dial action and review with Apple before iOS launch. No real emergency-provider promise. Privacy purpose strings, background modes, data labels and deletion path. [L8]
- TRAI TCCCPR/DLT applicability for OTP/bulk/SMS: approved vendors, sender IDs, templates, consent, categories and pricing confirmed before server SMS. No bypass. [T23]
- Billing digital features using Play Billing / Apple IAP or permitted eligible alternative billing with fee/compliance. India Play subscriptions advertised 15% standard, alternative billing reduction subject to terms. Taxes/refunds and rates validate. [L9]
- Accessibility, terms, grievance/contact, no claim of guaranteed life safety. Legal entity/name/IP/trademark/consumer terms and insurance suitability reviewed before public release.

### IP desk scan and action
Public patents show Life360 assigned US10911890B2 “Auto-resizing of geofences” and an international publication WO2015002816A1 concerning mobile group location accuracy. These are relevant search leads, not legal opinions; US/WIPO publication does not establish enforceability in India or infringement. Search InPASS official Indian register for family equivalents, claims, jurisdictions, expiry/legal status, device grouping/geofence/adaptive sampling/incident detection keywords and relevant other assignees; counsel completes claim charts on actual implementation, FTO and licensing/design alternative before commercial launch. Do not assume academic availability means unencumbered implementation or dataset licenses. No copy of competitor UI or source. Use approved OSS licenses, third-party data attribution and an SBOM. [IP1–IP3]

## 12. Non-functional requirements, SLOs and testing

Targets are pre-release experiments and internal engineering SLOs, not marketing promises. Report all cohorts including offline and unsupported conditions separately. Never label failed tests as “safe.”

| ID | Metric / gate | Target / validation |
|---|---|---|
| NFR-01 | Server availability | Proposed 99.9% monthly core API after public release; 99.9% ≈43m/month downtime allowance. Does NOT guarantee location/push delivery; track SLO by function. |
| NFR-02 | API latency | p95 <300ms ordinary authenticated reads and <500ms ingest ack at supported India-region controlled load, not including mobile network latency; no raw logs. |
| NFR-03 | Active trip freshness | Connected/allowed context median <30s, p95 <120s measured observation age at recipient, aggregate time stale/missed separately. |
| NFR-04 | Power | Additional median ≤5 percentage points over matched 24h baseline balanced mode; device-specific failures documented and supported scope narrowed. |
| NFR-05 | Geofence | ≥95% labeled eligible arrivals confirmed, <2 false notifications /100 journeys; p50/p95 delay, misses and uncertain separately. Not suppress all alerts to inflate precision. |
| NFR-06 | Offline | Valid unexpired authorized events reconcile in fault tests; duplicates don't trigger duplicate alerts; no older point as current; revoked/expired drop. |
| NFR-07 | SOS practice | ≥95% recipient explicit receipt within 30s in connected/permission-enabled controlled samples; report denominator, no receipt/misses, ack separately. Public wording no guarantee. |
| NFR-08 | Security | Zero known critical/high unmitigated findings; zero unauthorized reads/streams in test suite; independent review and remediation. |
| NFR-09 | Privacy lifecycle | 100% test revocation and deletion job cases; no raw status-only coordinates in queue/backend/analytics; backup restore tombstone test. |
| NFR-10 | Usability | ≥90% correctly identify stale vs arrived vs unconfirmed in small adult sample; accessible flows no forced precision; documented language test. |
| NFR-11 | Crash stability | Target ≥99.5% crash-free sessions (privacy-safe telemetry), ANR observed per supported cohort. |
| NFR-12 | Recovery | Public launch proposed RPO ≤15 min, RTO ≤60 min for backend, to prove by restore/failover; pilot may have lower explicit reliability no emergency guarantees. |
| NFR-13 | Cost | Net revenue per active household exceeds measured variable cost at sustained target conversion; guardrails per map SKU, egress, OTP/SMS and traffic. |
| NFR-14 | Support | Defined staffed hours, abuse/security escalation, incident/runbook owner; no promise 24/7 emergency staff. |

### Testing strategy
- Unit: Kotlin pure rules (dwell, accuracy, freshness, sequence, permission/revoke, mode); backend grant authorization, scheduler, state machines, expiry, idempotency, transactional outbox, timezone.
- Contract: mock location/push/map, OpenAPI, error codes, upgrade/migration, push receipt vs acknowledgement; duplicate/late/client clock; no API access by arbitrary id.
- Integration: Postgres/PostGIS, transaction race, restore, FCM sandbox/account only, batch offline replay, Redis optional/cache invalidation, data purge, store purchase sandbox.
- Device matrix: Samsung, Redmi/POCO, Vivo/iQOO, OPPO/Realme, stock Android, low-memory model; at least 2 carrier networks and OS versions, screen off, ordinary commute, baseline power, battery saver/Doze, app background/force-stop/reboot, tunnel, wifi/data transitions, revoked precise/background, storage full, clock, notification denied. Match real user sharing modes; test safe ordinary journeys only, no risky behavior.
- Crossover methodology: same route and comparable handset settings, randomize run order, log no household addresses, known public checkpoint and reference timestamps, measure per device and environment, p50/p95, missing and error distribution. Compare fixed interval and adaptive and competitor use legally. Android Power Profiler (where supported), system tracing/Macrobenchmark/Batterystats; Battery Historian no longer actively maintained [T24]. Privacy-sensitive test datasets synthetic/consenting, segregated, deleted after purpose.
- Fault: egress loss, DNS, 429/5xx, queue cap, process death, network offline, time skew, duplicate/out-of-order, token/grant revoke mid-stream, push TTL expiry, server restart/DB failover. No stale notification retry as current.
- Security: abuse cases, IDOR cross-circle, old grants, invite guessing, rogue staff, malicious payload, blocked users, session replay, app logs/backups with location artifacts, self/export, restore after deletion; repeat on release. 
- UX: native speaker translation, comprehension of uncertainty/permissions and SOS evidence; no mode change by viewer, support resources reachable. Run practice alerts; do not contact official emergency services in tests.
- Performance: baseline small segment and 5–10× bursts, active streams/fanout and offline backlog, DB indexes/storage/queue oldest age, rate limits; evaluate p95 and fail-open vs fail-closed; authz fail closed. Production synthetic canaries no real alerts or PII.

## 13. Infrastructure and cost model

### Load model (sensitivity, not forecast)
Assume 200 incoming events per active device/day, 30 days, 200 bytes logical payload per event (excludes HTTP/TLS, indexes, backups, replication; actual measured).
| Active devices | Monthly events | Avg events/s | 10× burst | Logical event bytes/month |
|---:|---:|---:|---:|---:|
| 1,000 | 6m | 2.31 | 23.1 | 1.2 GB |
| 10,000 | 60m | 23.15 | 231.5 | 12 GB |
| 100,000 | 600m | 231.5 | 2,315 | 120 GB |

At 48h raw history retention, even pessimistic all-point storage for 10k devices ≈4m rows /0.8 GB logical payload plus overhead, but actual status-only/default-history-off should reduce substantially. Device active counts are not households. Measure message fanout: events × active authorized viewers × foreground fraction; e.g. 60m×2×10%=12m potential outbound updates monthly, before coalescing. Cap stream refresh and send only to authorized active watchers, not every member constantly. Use batching, backpressure, drop superseded nonurgent live state without losing consent/alert obligations. Never treat alert idempotency as permission to duplicate user-visible SOS.

### Mapping cost scenarios
Eligible Google Maps India Geocoding: 70k free/month, $1.50/1k through 5m, $0.38/1k beyond 5m in published tier, before tax/exchange; verify billing region/SKU. [T8,T9]
| Scenario | Geocodes/month | Indicative monthly geocoding only |
|---|---:|---:|
| 10k devices × 1/week | ~43k | $0 within threshold if no other same-SKU usage |
| 10k × 5/day | 1.5m | $2,145 |
| 10k × every incoming event (200/day) | 60m | $28,295 (4.93m×$1.50/1k +55m×$0.38/1k) |
These illustrate how every-point reverse geocoding destroys cost economics. Native renderer listed $0, other Places/Routes requests separate; verify usage, eligibility, terms and costs. No assumption Mappls/third-party tiles free.

### Deployment progression
R0: local Docker Compose, Postgres PostGIS, fake push, no real data. R1: small India-region app instance(s), managed DB or isolated managed Supabase DB in confirmed supported region, HTTPS ingress, automated backup, budget alerts, secure secrets, separate sandbox; no public safety promise. Public: two app replicas across failure domains, managed DB with appropriate high availability/PITR, health check, load balancer, outbox worker, monitor, restricted VPC, audited infrastructure as code, emergency rollback. Redis optional when latency/fanout measured, partition history/retention, horizontal scale and queue only if bottleneck. AWS exact Mumbai costs depend on region/config, not confirmed live quote; use AWS calculator after chosen instance, storage, IOPS, egress, load balancer, backups. Supabase Pro listed baseline $25/month before usage; no assumption high-scale included. Firebase Firestore counts writes, reads and other usage; FCM itself listed no-cost, not guaranteed delivery. [T15–T19]

Monthly total = compute + DB CPU/IO/storage/backup + CDN/egress + map SKU + auth messages + SMS + observability + support + security/compliance + payment fees/refunds/tax + contingency. Implement budget alarms and quotas at 50/80/100% usage thresholds, degrade optional reverse geocode/route conveniences first, never silently disable privacy or core alert states. Provider-specific rate tables separately reviewed before launch. No arbitrary “₹500/month supports millions.”

### Business sensitivity (proposed plan, not validated financial projection)
Price test ₹79/₹99/₹149 per household/month; Traxl ₹100 reference. Annual ₹799–999 hypothesis. Core free includes a practical group (initial up to 6 adults, 1 circle, 3 saved places), check-ins, essential live sharing, manual SOS, arrival and privacy; do not block active alert/journey at quota. P1 convenience paid: multiple groups, more places, opt-in own history (review retention), convenience reports, iOS parity when approved. No paying for “more accurate emergency SOS”; no location ads; no third party data monetization. Billing cancellation/refund/restore and expiry never revoke privacy or core safety.
At ₹99/month, 5% household conversion and illustrative 15% fee: gross ₹4.95 per active household/month, after fee ₹4.2075. If variable cost across all active households ₹2, contribution ~₹2.21 per active household before fixed costs,tax,acquisition/refunds; ₹5 cost makes model negative. At 10k households/500 paid: gross ₹49,500; after illustrative fee ₹42,075 not profit. Target measured retention, actual paid conversion, support cost and infrastructure per active household; seek evidence before raising spending or paid campaigns. No conversion inferred from Life360 ratios.

## 14. Operational procedures, runbooks and admin

**Non-emergency support:** published hours, clear self-help and support escalation. No implied private monitoring center. Admin sees aggregate API uptime/freshness/notification failure, anonymized device model/version cohorts, abuse case metadata; raw location not in routine console. MFA, roles product/support/security/finance separately, actions audit, entitlement management P1. 
**Outage:** status page and transparent in-app delayed state; alert latency monitored, outbox lag alarms, prevent replay stale notifications; notify users appropriately without leaking location, can direct to standard phone/emergency channels. On-call incident owner triage, rollback known safe version, restore and validate consent tombstones, document postmortem. No emergency call initiation by admin. 
**Privacy incident:** restrict access, preserve required limited security evidence, revoke tokens/keys, contain/not delete essential evidence improperly, legal/counsel notification deadlines incl CERT-In where applicable, notify affected persons as required, remediation; policy documented and rehearsed.
**Abuse report:** provide rapid block/revoke controls, minimize reporter visibility, do not contact alleged abuser automatically. Trained support route with privacy-aware workflow and official local resources. No security promise if another person controls phone/has screenshots. P0 report always available, not paid.
**Map/notification vendor outage:** maintain status/check-in if possible; unconfirmed alert if appropriate, show service state, optional map labels and retry with TTL, no bypass. Provider API cost spikes disable optional operations, not silently alert core.
**Release management:** feature flags default safe, mobile backward compatibility, migrations expand/contract, API versioning, canary/no real emergency drills, rollout 5%→25%→100% after health; crash/security/push/retention gates. Mobile rollback depends on release process; server flags only reduce capabilities without enabling hidden sharing.

## 15. Roadmap, resources and go/no-go

| Phase | Weeks (illustrative) | Primary owner(s) | Exit criteria |
|---|---|---|---|
| Discovery and technical/IP validation | 1–2 | Rahul + counsel/advisor as needed | interview summary, competitor app tests, policy/patent lead triage, supported-device target, chosen renderer/auth/region |
| R0 reliability vertical slice | 3–5 | Android/backend owner | grant model/unit tests, Kotlin prototype including status, adaptive/fixed power comparison, offline fault harness, location health |
| R1 MVP foundation | 6–8 | backend/Android | identity, invite/grants/revoke, encrypted queue, latest/authz, place rules, basic localized UI |
| R1 safety flow | 9–11 | product/Android/backend | trip state/deadline, manual SOS practice/outbox/ack, privacy controls, permission disclosure, test matrix |
| Pilot & hardening | 12–15 | product/UX/QA/security | 30–50 adult households if gates met, qualitative feedback and metrics, external security/legal review, store review, unit cost |
| R2 launch decision | 16+ | Rahul | go/no-go written, privacy & security passed, public SLO/runbooks, no false guarantees, support |
| R3 growth | after pilot | team | paid convenience, iOS only after policy review, regional languages, tested guest links |
| R&D track | later | safety/academic partner | consented/offline incident data, label/validation protocols, independent expert review |

Solo final-year student schedule may be longer than 16 weeks; do not promise dates. Small-team split when available: Android lead, backend/infra lead, QA/UX/localization + security/privacy counsel. Product owner signs acceptance. Use single repo or separate mobile/backend repos clear contracts; GitHub Actions, peer review and test gates. New project is separate from teacher-portal/VTUSync; no integration or reuse of existing student records. Optional voluntary community invitation only with proper consent and independent account.

### Sprint zero deliverables (start here)
1. One-page problem interviews/script and test consent; adult-only and opt-out.
2. Threat model, mode/permission flow and data inventory; initial policy review.
3. Native Kotlin prototype with synthetic fixture, event timestamps/accuracy, mock sharing status, background test on own phone.
4. Kotlin pure quality/geofence engine test suite with synthetic boundary traces.
5. Minimal Spring Boot app + PostGIS and auth/grant tests; HTTPS ingest with deterministic idempotency; simulator for 1k–100k devices and offline stress.
6. First on-device power measurements baseline vs adaptive; document unsupported devices.
7. Mock/practice alerts with provider acceptance vs ack. Never launch real alert to emergency service.
8. Record Go/No-Go decisions, vendor terms, actual costs and unresolved risk before feature expansion.

### Launch readiness checklist
- [ ] Adult eligibility, notices, mutual grants, scope/expiry and rapid revocation verified.
- [ ] Source-derived vs user-confirmed status labelled; no misleading live pins.
- [ ] P0 defect acceptance complete, true device tests and uncertainty/battery metrics documented.
- [ ] Offline/replay/scheduler/outbox/receipt scenarios tested; no real dispatch.
- [ ] Abuse/IDOR/privacy deletion/backups/security external review & remediation.
- [ ] Android background location, FGS, voluntary sharing/store declaration approved; listing truthful; App Store review separately later.
- [ ] DPDP/children/exemption/commencement, IP FTO and CERT-In/TRAI/billing evaluated by qualified counsel/providers.
- [ ] Vendor maps/SMS/DB contracts, budget alerts, actual infrastructure price quote, data-region/retention confirmed.
- [ ] Support staffed to defined hours, incident and restore drills, status page.
- [ ] Pilot activation/retention/repeat use, survey and willingness-to-pay actual commitments. Pilot goals ≥50% enrolled households mutual accept + first check-in, ≥40% activated active in week 4, ≥10 households actual paid interest/commit test; hypotheses only.
- [ ] No unvalidated automatic crash/fall/AI or guaranteed emergency safety claims; user docs describe limitations.
- [ ] Launch decision signed or explicitly defer/reroute to foreground-only mode.

### Key risks, decision register and open questions
| Risk / question | Severity | Action / gate |
|---|---|---|
| More local competition / low willingness to pay | High | Interview, matched benchmark; do not launch clones/features based on unverified differentiation |
| OEM/OS power restrictions | High | Prototype first; constrain supported devices/modes; show delayed status |
| Store rejection (monitoring/location/emergency) | High | Early policy review, self-sharing only; foreground fallback; no policy bypass |
| False or delayed alerts, missed events | High | Quality gating, practice, uncertainty and no guarantee; external review |
| Abuse/privacy breach | Critical | Minimal data, consent/expires, block/report, auth tests, security audit, staff least privilege |
| DPDP / staged compliance / minors | High | 18+ pilot, counsel, avoid child accounts until explicit approval |
| IP / patents and data licences | High | InPASS/FTO counsel, independent design and licence review; desk scan not clearance |
| SMS/OTP cost/DLT/coverage | Medium–High | Optional P1 vendor SMS, user composer/dialer, explicit volume and legal quote |
| Maps/DB cost | High | On-demand APIs, load tests, bill model, quotas/budget |
| False proof of safety or medical outcome | Critical | Avoid claims; safety status means source-confirmed event only, no phone=person assumption |
| Solo founder bandwidth | High | One vertical slice and stage gates; postpone iOS and AI |
| Region/languages/no-GMS | Medium | Confirm test phones, native speaker pilot and region-vendor support |

**Open decisions for Rahul after discovery:** final brand, exact target cohort/geographic expansion, whether balanced persistent live desirable or temporary journey-first (permission gate), group free limits, provider quote/auth identity method, minimum SDK/GMS support, actual retention periods with counsel, target price and paid benefits, budget/team/time, iOS priority, formal external safety research partner. This PRD provides recommended defaults and flags decisions that are not yet product commitments.

## 16. Evidence register and related reports

All links are direct source references from this research; web accessed 25 Dec 2026, dynamic pricing/policy must be rechecked at release. Referenced academic figures are study-specific; some articles abstract-only. No full systematic review, completed FTO, security audit, vendor contract, primary market research, competitor device testing or implementation occurred. No claim app is validated/prevents harm.

**Prior reports (Library):**
- Phase 1 market and competition: https://chatgpt.com/library?file_id=libfile_fde3_f-fc6e4a139998819185844790aeb10c67_0c0d310a4510819185de68b2dc8b0d02&account_id=personal
- Phase 2 academic research & engineering: https://chatgpt.com/library?file_id=libfile_fde3_f-e2686d805a8c81919694abf2fbbd5806_0c0d310a4510819185de68b2dc8b0d02&account_id=personal

**Market / competitors**
- M1 Life360 Q3 2026: https://investors.life360.com/news-releases/news-release-details/life360-reports-q3-2026-results
- M2 Statcounter India mobile OS: https://gs.statcounter.com/os-market-share/mobile/india
- M3 Traxl features and pricing: https://www.traxl.in/features ; https://www.traxl.in/pricing
- M4 Life360 Play India/reviews: https://play.google.com/store/apps/details?hl=en_IN&id=com.life360.android.safetymapd
- M5 Life360 accuracy/permissions/battery support: https://support.life360.com/hc/en-us/articles/23053384044311-Improve-Location-Accuracy ; https://support.life360.com/hc/en-us/articles/23053398402839-Life360-Permission-Settings ; https://support.life360.com/hc/en-us/articles/23053680910487-Troubleshooting-Battery-Levels
- M6 Google Maps sharing: https://support.google.com/maps/answer/15437054?co=GENIE.Platform%3DAndroid&hl=en
- M7 Life360 India iOS, free membership and dispatch: https://apps.apple.com/in/app/life360-family-safety-gps/id384830320 ; https://support.life360.com/hc/en-us/articles/23053409362967-Life360-Free-Membership ; https://support.life360.com/hc/en-us/articles/23053410919063-Life360-Free-Crash-Detection
- M8 Life360 Bubbles, temporary sharing, history and No Show: https://support.life360.com/hc/en-us/articles/23053376685463-Life360-Bubbles-Feature ; https://support.life360.com/hc/en-us/articles/39407118334103-Temporary-Location-Sharing ; https://support.life360.com/hc/en-us/articles/23053602225559-Location-Drive-History ; https://support.life360.com/hc/en-us/articles/34106208950935-No-Show-Alerts
- M9 JioLocate and Safetipin: https://jiolocate.jio.com/ ; https://play.google.com/store/apps/details?hl=en_IN&id=com.safetipin.mysafetipin

**Academic / datasets**
- A1 RAPS: https://www.cs.ucf.edu/~turgut/COURSES/EEL6788_AWN_Spr11/Papers/Paek-MobiSys10.pdf
- A2 a-Loc: https://www.microsoft.com/en-us/research/publication/energy-accuracy-trade-off-for-continuous-mobile-device-location/
- A3 LAB: https://www.microsoft.com/en-us/research/publication/the-latency-accuracy-and-battery-lab-abstraction-programmer-productivity-and-energy-efficiency-for-continuous-mobile-context-sensing/
- A4 Sensor-fused geofencing: https://doi.org/10.4108/icst.mobiquitous.2014.258038
- A5 On-device stay points: https://www.mdpi.com/1424-8220/16/10/1693
- A6 Batch operations: https://pmc.ncbi.nlm.nih.gov/articles/PMC11598413/
- A7 Urban multipath: https://www.sciencedirect.com/science/article/pii/S0263224123013301
- A8 2026 GNSS/PDR: https://www.mdpi.com/2072-666X/17/3/353
- A9 HMM map matching: https://doi.org/10.1145/1653771.1653818
- A10 WreckWatch: https://www.dre.vanderbilt.edu/~jules/wreckwatchj.pdf
- A11 Motorcycle fusion abstract: https://ieeexplore.ieee.org/abstract/document/11735735/ ; professionally collected two-wheeler IMU dataset https://www.sciencedirect.com/science/article/pii/S2352340919301799
- A12 Unique in Crowd: https://www.nature.com/articles/srep01376
- A13 Geo-indistinguishability: https://arxiv.org/abs/1212.1984
- A14 historic Life360 forensic study: https://www.sciencedirect.com/science/article/pii/S2666281722001597
- A15 Youth boundaries, JCMC 2026: https://doi.org/10.1093/jcmc/zmag010
- A16 India Safetipin critical HCI study: https://doi.org/10.1145/3572334.3572392
- A17 Safety app analysis: https://pubmed.ncbi.nlm.nih.gov/30854941/
- A18 Older adult GPS systematic review: https://pmc.ncbi.nlm.nih.gov/articles/PMC8546532/
- A19 Warning trust: https://www.sciencedirect.com/science/article/pii/S092575352400314X
- A20 Novice/low literacy design: https://www.microsoft.com/en-us/research/publication/designing-mobile-interfaces-for-novice-and-low-literacy-users/
- A21 Abuse of automation: https://www.usenix.org/conference/usenixsecurity25/presentation/zhang-shirley
- A22 GNSS dataset: https://www.kaggle.com/competitions/smartphone-decimeter-2023/data ; https://www.ion.org/gnss/googlecompetition.cfm
- A23 Transport mode dataset: https://www.sciencedirect.com/science/article/pii/S2352340923005814 ; Indian road research https://iiits.ac.in/research/research-groups/edge-intelligence-and-distributed-systems-eids-lab/

**Technical / vendors**
- T1 Android background FGS restrictions: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- T2 Android background location/battery https://developer.android.com/develop/sensors-and-location/location/battery
- T3 Foreground service types https://developer.android.com/develop/background-work/services/fgs/service-types
- T4 Transitions/geofencing https://developer.android.com/develop/sensors-and-location/location/transitions ; https://developer.android.com/develop/sensors-and-location/location/geofencing
- T5 Doze https://developer.android.com/training/monitoring-device-state/doze-standby
- T6 Android Location accuracy/time https://developer.android.com/reference/android/location/Location
- T7 WorkManager https://developer.android.com/reference/androidx/work/PeriodicWorkRequest
- T8 Google India price list https://developers.google.com/maps/billing-and-pricing/pricing-india
- T9 Google India billing FAQ/eligibility https://developers.google.com/maps/billing-and-pricing/india ; https://developers.google.com/maps/billing-and-pricing/india-overview
- T10 Mappls Android SDK https://developer.mappls.com/mapping/android-sdk/
- T11 Mapbox pricing https://www.mapbox.com/pricing
- T12 MapLibre https://maplibre.org/ ; OSM tile policy https://operations.osmfoundation.org/policies/tiles/
- T13 Google Places data content policy https://developers.google.com/maps/documentation/places/web-service/policies
- T14 PostGIS ST_DWithin https://www.postgis.net/docs/ST_DWithin.html
- T15 AWS RDS PostgreSQL https://aws.amazon.com/rds/postgresql/pricing/
- T16 AWS Lightsail https://aws.amazon.com/lightsail/pricing/
- T17 Supabase realtime & DB cost https://supabase.com/docs/guides/realtime/pricing ; https://supabase.com/kb/faqs/platform/database-only-cost
- T18 Firestore billing https://firebase.google.com/docs/firestore/pricing
- T19 FCM and Firebase pricing https://firebase.google.com/docs/projects/billing/firebase-pricing-plans
- T20 FCM priority/delivery https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-priority ; https://firebase.google.com/docs/cloud-messaging/understand-delivery
- T21 Android sensitive permissions https://support.google.com/googleplay/android-developer/answer/16558241
- T22 MHA ERSS https://www.mha.gov.in/scheme/dial-112-emergency-response-support-system-erss ; official app https://play.google.com/store/apps/details?gl=in&hl=en&id=in.cdac.ners.psa.mobile.android.national
- T23 TRAI advice to senders https://www.trai.gov.in/advice-to-senders/
- T24 Android power profiling https://developer.android.com/studio/profile/power-profiler ; https://developer.android.com/topic/performance/power/battery-historian.html

**Security/regulatory/IP**
- S1 OWASP BOLA https://api-security.owasp.org/editions/2023/en/0xa1-broken-object-level-authorization/
- S2 OWASP MASVS https://mas.owasp.org/MASVS/02-Frontispiece/ ; storage https://mas.owasp.org/MASVS/05-MASVS-STORAGE/
- S3 Play deletion https://support.google.com/googleplay/android-developer/answer/13327111
- L1 DPDP Act https://www.indiacode.nic.in/bitstream/123456789/22037/1/a2023-22.pdf
- L2 MeitY DPDP Rules (Fourth Schedule) https://www.meity.gov.in/static/uploads/2025/11/53450e6e5dc0bfa85ebd78686cadad39.pdf
- L3 Official commencement https://www.meity.gov.in/static/uploads/2025/11/c56ceae6c383460ca69577428d36828b.pdf
- L4 CERT-In directions/FAQ https://www.cert-in.org.in/PDF/CERT-In_Directions_70B_28.04.2022.pdf ; https://www.cert-in.org.in/PDF/FAQs_on_CyberSecurityDirections_May2022.pdf
- L5 Play background location https://support.google.com/googleplay/android-developer/answer/9799150
- L6 Play monitoring/malware https://support.google.com/googleplay/android-developer/answer/9888380
- L7 Play sensitive permissions https://support.google.com/googleplay/android-developer/answer/16558241
- L8 Apple review (5.1.5 and other relevant sections) https://developer.apple.com/app-store/review/guidelines/
- L9 Play service fee and India alternative billing https://support.google.com/googleplay/android-developer/answer/112622?hl=en-IN ; https://support.google.com/googleplay/android-developer/answer/13306652
- IP1 Life360 geofence patent lead https://patents.google.com/patent/US10911890/en
- IP2 Life360 group location publication lead https://patents.google.com/patent/WO2015002816A1/en
- IP3 IP India InPASS https://www.ipindia.gov.in/pages/patents/learn/public-search/inpass

## 17. Approval decision
Approve only R0 discovery and reliability prototype now. R1 depends on measured feasibility, consent/security architecture, explicit policy path and user demand. Public safety offering requires validated gates and review. The long-term product may grow into a family safety network, but a trustworthy, status-first, voluntary journey experience is the first product to prove.

**Product owner approval:** pending • **Security/privacy/legal review:** pending • **Implementation and measured tests:** pending.


---

## 18. v1.1 Addendum — Research-Backed Safety, Commute, Senior & Trust Requirements (1 Jan 2027)

Added following competitive review (**Life360** + user complaints, **Paralino**, **OpenFamily**, **Kin-Tracker**, **GroupTrack**, **Grid**, **OwnTracks**, **Traccar**, **Dawarich**, **Hauk**, **Apple Check In**, **Noonlight**, **Pixel Personal Safety**, **Samsung Safety & Emergency**, **112 India / T-Safe**, **Safetipin**, **bSafe**, **Snug Safety**) and the local academic plan. All items preserve WithFam's adult-only, voluntary, honest-limits, zero-data-broker principles.

| PRD | Feature | Priority | Honest Specification & Guardrails |
|---|---|---|---|
| FR-41 | **Human Alert Acknowledgement** | P0 | Add visible delivery + ownership states on SOS, Ride Check, and Overdue Arrival alerts (`Sent` → `Delivered` → `Seen by <Name> · Calling now`). One-tap **`I’m checking on them`** notifies the circle to avoid duplicate panic calls. Never mark silence as "safe". |
| FR-42 | **Nearby Quota Resilience & Fallback** | P0 | Persist `nearbyCache` to disk (30–60 min TTL per ~500 m cell), skip redundant fallback calls on `HTTP 403` / quota errors, surface honest limit message instead of "none found", and offer a one-tap **Search in Google Maps** fallback (`geo:lat,lon?q=...`). |
| FR-43 | **Offline SMS SOS Fallback** | P0 | When cellular data is unavailable (basements, lifts, highways), provide a one-tap `ACTION_SENDTO` pre-filled SMS containing last known GPS, Maps link, observation timestamp, battery %, and optional cab/auto plate note. User-initiated only; no hidden background SMS. |
| FR-44 | **Last-Seen Context Label** | P0 | Replace bare stale timestamps (e.g. `"2 h ago"`) with honest context where available: `"Last seen near Indiranagar · Battery 18% · Connection lost"`. Explicitly distinguish paused, offline, and low-power reserve. |
| FR-45 | **Passenger vs Driver Trip Toggle** | P0 | On any recorded trip, allow one-tap **`I was a passenger`** (or `Bus / Auto / Metro`) correction that excludes that ride from personal road habit stats (`Overspeeding`, `Phone use`, `Quick pickup`, `Sudden brake`). Addresses Life360's top false-blame complaint. |
| FR-46 | **Cab / Auto Safety Card** | P1 | Optional user-entered vehicle plate number (e.g. `KA 01 AB 1234`), driver name/photo note, and gentle boarding checklist attached to an active trip & Circle SOS draft. No unverified Vahan scraping or guarantee claims. |
| FR-47 | **Safety Check-In Timer ("Walk With Me")** | P1 | Quick `15 / 30 / 60 min` timer (Pixel Personal Safety pattern) reusing `wfTimers`. User confirms safe with tap or PIN before expiry; if missed, server notifies circle `"Check-in unconfirmed"` with last permitted location. |
| FR-48 | **Route Deviation Gentle Nudge** | P1 | Active trips with a chosen destination only: if phone moves `> 500 m` off-route for `> 2 min`, show a quiet local prompt (`"Detour detected — everything okay?"` → `All good` / `Open SOS`). Never auto-escalates without consent or missed check-in. |
| FR-49 | **Quick SOS Widget & Quick Settings Tile** | P1 | Home-screen widget and Android Quick Settings tile opening **SOS** or **Safety Check-In Timer** in one tap without searching the app drawer. |
| FR-50 | **Fake Incoming Call Deterrent** | P1 | Local-only realistic incoming call screen (custom caller label like `"Dad"` / `"Amma"`, optional 10 s delay) to calmly step out of an uncomfortable cab or situation. Zero network calls, zero recording. |
| FR-51 | **Daily Parent Check-In (Senior Mode)** | P1 | Optional once-a-day gentle prompt (e.g., `9:00 AM`) with a large **`Good morning · I’m OK`** pill. If missed past grace period, notifies circle to call. Paired with large-touch UI, Kannada/Hindi labels, and no intrusive inactivity spyware claims. |
| FR-52 | **Encrypted Emergency & Medical ID Card** | P1 | Local Keystore-encrypted card in **Safety** (blood group, allergies, key medicines, preferred hospital, family numbers) plus guided shortcut to Android's native **Lock Screen Medical Info** so first responders can view it while locked. |
| FR-53 | **Muted Phone Help (Honest OS Guidance)** | P1 | Because Android blocks third-party apps from reliably bypassing Silent/DND without intrusive overrides, show a helpful tip/shortcut for Google **Find My Device (`Play Sound`)** inside a member's sheet when they are at Home and unreachable. |
| FR-54 | **Biometric App Lock & One-Tap Safety Reset** | P1 | Optional fingerprint/face unlock guarding WithFam or sensitive actions (Bubble, invites, member removal, export/delete). Add one-tap **`Safety Reset`** (pause all sharing, revoke outgoing grants, cancel pending invites, sign out other devices). |
| FR-55 | **Invite Preview, Revocation & Pause Invites** | P1 | Show `"Joining '<Circle Name>' · Created by <Owner>"` before redeeming an invite code; let admins list/cancel unused codes and toggle **`Pause new invites`**. |
| FR-56 | **Hold-to-Release SOS + Optional Duress PIN** | P2 | Optional hold-while-walking trigger inside **SOS**: releasing without entering a 4-digit PIN within 15 s starts Circle SOS silently. Optional Duress PIN dismisses UI visually while quietly triggering Circle SOS (*explicitly document that it cannot guarantee safety if someone watches closely or controls the device*). |
| FR-57 | **Automatic Privacy Zones (Auto-Bubble)** | P2 | Allow saving specific places (e.g. Gym, Hostel, Friend's house) as **Bubble Zones** that automatically activate honest `~1 km` Bubble mode on entry and lift it on exit (inspired by Paralino). |

### Build Waves
1. **Wave 1 (Quick Wins):** FR-42 (Nearby `403` + disk cache + Google Maps fallback) · FR-43 (Offline SMS SOS fallback) · FR-44 (Last-seen context label) · FR-41 (Human Alert Acknowledgement) · FR-45 (Passenger vs Driver toggle).
2. **Wave 2 (India Commute & Everyday Safety):** FR-46 (Cab/Auto Safety Card) · FR-47 (Safety Check-In Timer) · FR-49 (Quick SOS Widget / QS Tile) · FR-50 (Fake Incoming Call) · FR-52 (Encrypted Medical ID Card) · FR-53 (Muted Phone Help).
3. **Wave 3 (Privacy, Senior & Security Moat):** FR-07 (Status-only mode) · FR-54 (Biometric Lock + Safety Reset) · FR-55 (Invite Preview & Pause) · FR-51 (Daily Parent Check-In) · FR-25 (Kannada + Hindi) · FR-48 (Route Deviation Nudge).
4. **Wave 4 (Scale & Research):** FR-34 (Expiring Web Guest Trip Link) · FR-36 (Multiple Circles) · FR-56 (Hold-to-Release + Duress PIN) · FR-57 (Auto Privacy Zones) · E2EE payloads · 6-phone India battery benchmark.

### Anti-Patterns Explicitly Excluded
- Selling location or driving telemetry to data brokers/insurers (Life360 Arity backlash).
- Punitive location-disabled alerts (`"X turned off location!"`).
- Penalizing bus/auto/car passengers for driving habits.
- Paywalling core SOS, Bubble privacy, or battery alerts.
- Fake/spoofed GPS coordinates or claiming unconfirmed silence means `"safe"`.
- Hidden background tracking, raw always-on sensor logging, or automatic `112` dialing without human confirmation.

### Implementation Status Addendum (Waves 1–6 Completed)
- **Wave 1 (`FR-41`–`FR-46`):** Shipped & verified live on `emulator-5554`; `acks` Firestore rules deployed.
- **Wave 2 (`FR-47`, `FR-49`, `FR-50`, `FR-52`, `FR-53`):** Shipped & verified live (`FakeCallScreen`, `SafetyCheckTimer`, `MedicalIdStore`, `WithFamSosTileService`, Find My Device card).
- **Wave 3 (`FR-07`, `FR-25`, `FR-48`, `FR-51`, `FR-54`, `FR-55`):** Shipped & verified live (`StatusOnlyStore`, `Safety reset` without biometric lock per user choice, invite preview/revoke/pause, `DAILY_OK`, `RouteDeviationDetector`, 5-language table).
- **Wave 4 (`FR-34`, `FR-36`, `FR-56`, `FR-57`):** Shipped & verified live (`wfGuestLinks/{token}`, `MultiCircleStore`, salted SHA-256 Cancel + Duress PIN, `AutoBubbleStore`).
- **Wave 5 & 6 (Security, Play Store & Hosting):**
  - Real `AES-256-GCM` encryption (`WithFamCrypto`) with Android Keystore device key + `#k=` QR key-exchange helpers; `MedicalIdStore` double-sealed; `NearbyDiskCache` encrypted.
  - `READ_CONTACTS` removed (uses system Contact Picker); Android 12+ `data_extraction_rules.xml` & `backup_rules.xml` added.
  - Mandatory in-app **`Delete account & data`** + **`Export my data (JSON)`** (`FR-27`).
  - Firebase Hosting live at `https://withfam-ec54d.web.app` (`/privacy/`, `/delete-account/`, `/trip/<token>` with `noindex, nofollow, noarchive` and `X-Frame-Options: DENY`).
  - Modern Coral Pop squircle-dot QR code (`CustomQrCode`) verified via ZXing.
  - See [docs/play-store-checklist.md](docs/play-store-checklist.md) and [docs/prd-status.md](docs/prd-status.md) for remaining Play Console manual steps and 6-phone India OEM benchmark.
