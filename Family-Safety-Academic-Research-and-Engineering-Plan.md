# Family Safety Platform for India
## Phase 2 — academic literature review, system design and experimental implementation plan
25 December 2026 | Prepared for Rahul | Research and design, not a validated safety system

### Executive decision
Use an original **context-aware, privacy-preserving safety engine** as the product foundation. Instead of requiring constant high-frequency precise location, combine explicit user sharing choices, adaptive sensing, uncertainty-aware geofences, local event detection, resilient transport, scheduled check-ins and a transparent human acknowledgement workflow. This supports status-only reassurance as well as authorized live maps. An India-specific implementation is a testable differentiation, not a claim of scientific novelty or superior measured performance. Start with consenting adult users, supported Android devices and manual SOS; defer automated crash/fall alerts, safer-route recommendations and child tracking.

## 1. Review method and evidence limits
Targeted literature searches through scholarly publishers, author-hosted manuscripts, institutional repositories, and PubMed/PMC. Topics: energy-aware smartphone sensing, geofence accuracy, GNSS error, event-based data transmission, transport classification, crash detection, location privacy, family autonomy, elder care, warning trust, and Indian safety/accessibility. Official Android/FCM documentation used for implementation constraints. This is a narrative technical review (not a systematic meta-analysis): some sources were available in full text, others only as abstracts/metadata. No lab experiments, direct interviews, full dataset ingestion or current Life360 security assessment were performed. Do not use historical experimental findings as modern handset guarantees. All thresholds and release criteria below are proposed for measurement, not actual results.

## 2. Evidence-to-design matrix
| ID | Paper (year) / evidence | What transfers | Limitation / decision |
|---|---|---|---|
| E01 | Paek, Kim & Govindan, RAPS, MobiSys 2010 [1]. Adaptive positioning prototype, >3.8x phone lifetime vs always-on GPS. | Motion and uncertainty budget drive sampling. | Nokia N95-era hardware, not modern Android savings forecast. |
| E02 | Lin et al., a-Loc, MobiSys 2010 [2]. Sensing accuracy vs energy varies by application context. | Balanced vs active trip profiles; priority selection. | Old phones/providers. Use Fused Location APIs, not their implementation verbatim. |
| E03 | EnLoc, INFOCOM 2009 [3]. Energy-aware location prediction. | Avoid needless stationary fixes. | Predictions must never be displayed as measured locations. No covert historical routine inference. |
| E04 | LAB/Senergy, 2013 [4]. Requirements express latency, accuracy and power tradeoff. | Parameter objects with latency/freshness and quality budgets. | Not a single universal setting. |
| E05 | Nakagawa et al., MobiQuitous 2014 [5]. 79% fewer positioning fixes than historical Android geofence baseline; detection delay within 3 min in study. | Motion-aware local triggers, distance bands, dwell confirmation. | Fix count is not battery percentage. Modern Android behavior must be measured. |
| E06 | Full On-Device Stay Points Detection, Sensors 2016 [6]. On-device stay-point middleware evaluated against cloud raw-fix transmission. | Evaluate saved-place arrival on handset; transmit authorized semantic events. | Device can miss events; retain uncertainty and server deadline fallback. |
| E07 | Batch Operations energy pattern, 2024 [7]. Android GPS/4G batching experiments. | Batch non-urgent positions; urgent alerts bypass batching. | No fixed savings quoted; measure modern radios. |
| E08 | Characterization and mitigation of urban GNSS multipath effects, Measurement 2023 [8]. Reflected/blocked satellite signals harm urban accuracy. | Quality gating, uncertainty radius, avoid teleportation. | Raw-GNSS techniques and reported results do not automatically apply to Fused Location. |
| E09 | Robust Adaptive Filtering Framework, Micromachines 2026 [9]. Outdoor test: horizontal RMSE 4.4307 m GNSS vs 3.28 m fusion. | R&D on GNSS/PDR sensor fusion. | Initial position, orientation, environment and drift limit applicability. Don't claim 3 m accuracy. |
| E10 | Newson & Krumm, ACM SIGSPATIAL 2009 [10]. HMM road map matching with noisy/sparse points. | Optional retrospective route rendering. | Not ground truth; don't force walkers/metro users onto road or use snapped points for emergency decisions. |
| E11 | WreckWatch, Mobile Networks and Applications [11]. Context plus multiple smartphone sensors; false-positive problem. | Later research, not production dispatch. | Older car study: not motorbike evidence. |
| E12 | A Smartphone Multi-Sensor-Fusion App for Motorcycle Crash Detection, IEEE 2026 [12]. Reported threshold-fusion precision 0.986, recall 0.868, F1 0.923; false-positive rate 0.3% on labelled workload. | Investigate multi-sensor incident candidates and user confirmation. | Abstract-only; real-world prevalence/device/placement/split unknown. Never market as 97.6% real-world accuracy. |
| E13 | Dataset on powered two wheelers fall and critical events, 2019 [13]. Controlled professional experiments with motorcycle-mounted IMUs. | Offline baseline/replay of rare-event signals. | Different sensor placement from a phone in pocket. Never recreate crashes. |
| E14 | Collecty multimodal dataset, Data in Brief 2023 [14]. Phone sensors across travel modes. | Explore mode classification in offline experiments. | No representative Indian auto-rickshaw/motorbike data established. |
| E15 | Unique in the Crowd, Scientific Reports 2013 [15]. Four spatiotemporal points uniquely identified 95% in particular carrier dataset. | Treat location history as sensitive even under pseudonyms. | Dataset-specific; not universal re-identification rate. |
| E16 | Geo-Indistinguishability, CCS 2013 [16]. Formal location privacy using controlled randomized noise. | Optional research on privacy-preserving estimates. | Repeated reports compose privacy loss; cannot use noise to certify arrival or SOS accuracy. |
| E17 | Family locating sharing app forensics: Life360 as case study, 2023 [17]. Sensitive artifacts from older Life360 v21.9.0 devices. | Local cache threat model, backups, logs, encryption, session controls. | Not evidence of current Life360 vulnerability. |
| E18 | Intimate surveillance of the ordinary, JCMC 2026 [18]. 147 Belgian teens, 21 focus groups: acceptance conditional on relationships, frequency and purpose. | Scope per contact, status-only, time-limited sharing, no override. | Youth sample not Indian adult users; validate in India. |
| E19 | Gupta et al. Rethinking Safe Mobility, ICTD 2022 [19]. Case analysis and six interviews on Safetipin, power and responsibility. | Support autonomy, user-selected trips, no gendered defaults or victim-blaming. | Exploratory study, no causal safety efficacy. |
| E20 | Content analysis of personal safety apps, Violence Against Women [20]. Safety apps often intervene during/after incident; evidence of crime prevention limited. | Reassurance and alert coordination rather than prevention guarantee. | Feature analysis, not proof of effectiveness. |
| E21 | Mobile safety alarms based on GPS in older adults, systematic review 2021 [21]. Insufficient evidence of clinical effectiveness. | Optional reminders and simple communications, no health status inference. | Phone is not necessarily with person. |
| E22 | Check or reject? Trust and motivation in app warnings, Safety Science 2025 [22]. False alarms reduced trust/motivation in field experiments. | Alert quality, reason, certainty, user cancellation, acknowledgment. | Fire alarm context; transfer as hypothesis. |
| E23 | Medhi et al., Designing Mobile Interfaces for Novice and Low-Literacy Users, TOCHI 2011 [23]. Mixed-country usability research including India. | Language, icons + labels, comprehension tests, optional audio feedback. | Test elderly adults locally; calls/voice not inherently safer. |
| E24 | USENIX Security 2025, Abusability of Automation Apps in IPV [24]. Abuse through automation, insufficient controls/visibility. | Inspect all automated rules, no silently configured tracking; allow individual revoke/report. | Different app category; design threat lessons. |
| E25 | Koradia et al., First Impressions on the State of Cellular Data Connectivity in India [25]. Historical rural/urban cellular measurements. | Test interruption and multi-network recovery. | Predates 4G/5G rollout; not current performance estimates. |

## 3. Engineering architecture and product modes
### Product modes (user owns sharing)
- **Off:** stop recording/uploading location for sharing; no hidden background collection. Revocation closes streams and invalidates invites immediately on server, and clients clear caches as possible.
- **Status-only:** opted-in device checks authorized place/trip or manual check-in locally and sends semantic event (arrived, not confirmed, I'm OK). No routine raw point upload. If permission absent, manual check-in works. Device assertion is not independent proof.
- **Approximate:** report an intentionally coarse location, with separate explicit privacy radius/region from sensor accuracy. Do not send exact underlying points to viewer. Use stable region/hysteresis and minimize frequency; never claim coarse grid is formally anonymous, or permit arbitrary viewer geofence queries that reveal precise position.
- **Balanced live:** consented approximate or exact updates only within explicit scope; low-rate/OS-limited background sensing.
- **Active trip:** user chooses destination, duration, precision and recipients; location foreground service started from allowed visible workflow when needed; persistent notification; expires automatically. User controls cancellation and precision. Active journey is not continuous work-around for permissions.
- **Manual SOS:** user initiates, last permitted location with timestamp and uncertainty if available, plus clear call action. Alert visible, free, no forced precise sharing override or dispatch guarantee.

### Modules
Android Kotlin: consent coordinator, permissions/health diagnostics, LocationController wrapping FusedLocationProviderClient, optional ActivityRecognition transitions, GeofenceReceiver, active-trip FGS, QualityEngine (pure Kotlin), RuleEngine (pure Kotlin), encrypted Room queue, SyncWorker, AlertDispatcher, accessibility UI, secure local settings. No raw sensor logging by default. Server: Spring Boot modular monolith; identity/grants, events/ingest, trip scheduler, alert state machine, outbox, realtime stream, data lifecycle. Postgres/PostGIS, optional Redis for authorized latest-state cache, FCM/APNs push. Do not require Redis or Kafka before benchmarks.

## 4. Adaptive sampling algorithm (R1)
Goal: minimize device energy and network load while maintaining bounded freshness where OS permits. Separate sampling, upload and UI-refresh rates. No requirement to sample if grant revoked.

Input: activity (STILL/WALK/IN_VEHICLE/UNKNOWN), last observed point age, accuracy radius, estimated movement speed, current enabled sharing mode, whether approaching permitted destination, battery state, OS state and permission. Parameters versioned remotely only inside explicit user sharing preferences; remote config may tune rate but never expand privacy scope.

Suggested conservative prototype target:
| State | Requested sensor profile | Upload |
|---|---|---|
| STILL | balanced, 5–15 min when OS permits, motion/geofence trigger | event or 5–15 min permitted heartbeat |
| MOVING | balanced, 60–180 s | meaningful movement or bounded age |
| ACTIVE_TRIP | higher quality, 15–30 s when allowed | current point; nonurgent history batched |
| APPROACHING | temporary higher quality only while allowed | fresh quality-validated arrival |
| LOW_BATTERY | conserve; explain reduced frequency | essential event; alert not batched |
| UNKNOWN / degraded | quality/freshness-aware limited retry | mark last observed stale, not infer current |
| PAUSED | none | revocation only |
| SOS | authorized, user-visible, short-lived higher freshness if supported | immediate attempt and retry within expiry |

Heuristic uncertainty budget (not an actual confidence interval): U = last_accuracy_m + conservative_speed_mps × elapsed_seconds. Re-request fix if U exceeds mode-specific tolerance, deadline nears, activity changes or maximum age expires, subject to cap and OS. Example moving at 1.5 m/s with 20 m initial reported accuracy, after 60 s heuristic U=110m. Do not use U as proof person is within radius or display predicted coordinate as measured. Avoid historical habit model in MVP; it has privacy and generalization costs. Do not repeatedly toggle physical GNSS yourself; request provider profiles using Android APIs. In background, OS may deliver only sporadically. Android docs: [26–29].

A/B offline simulation: fixed 60s request baseline vs adaptive policy, same reference trace. On handset use crossover (randomize order, comparable routes/network/display settings) with actual OS APIs. Compare battery (additional percentage points or measured mWh where supported), fresh fix proportion, latency, position errors, missed arrival, update count and bytes. Power Profiler on supported devices; system tracing/Macrobenchmark or Batterystats where suitable; Battery Historian no longer actively maintained [30].

## 5. Quality and geofence engine (R2)
Android accuracy radius is a platform estimate with nominal 68% probability, not guaranteed maximum error [31]. Maintain distinct fields: sensor accuracy, age, observation vs derived, privacy granularity, clock confidence and delivery. UI: fresh / delayed / last known / sharing paused / cannot confirm. Explicitly no battery-off inference from silence.

Validation: finite lat/lon, legal range, event time bounds, monotonic age on each boot, duplicate IDs, granted scope, accuracy thresholds, impossible jump check against previous valid sample + time + both uncertainty margins; reject or quarantine anomalous points rather than clamp every route. Device reboot/clock changes require new clock epoch; server receipt time not substitute for observation time. Don't discard every large jump when there is long outage. No interpolated segments for safety decisions. Optional filtered UI series must be labelled and preserve underlying time/accuracy while authorized.

Geofence heuristic: d = distance between measured phone position and owner-approved saved place centre, r = radius, a = sensor accuracy estimate. Define clear-inside candidate when d+a <= r_inner; clear-outside candidate when d-a >= r_outer. Choose r_inner=100m and r_outer=130m as experimental example; r_outer>r_inner for hysteresis. Other states uncertain, not an arrival/departure. Accuracy is nominal probabilistic, not deterministic; consecutive observations may have correlated errors. Require fresh, quality-eligible dwell evidence (e.g., two valid inside fixes at least 90s apart, no known outside/unknown interruption, max gap bounded); offer explicit check-in as separate user-confirmed event. Native geofence transition wakes evaluation if permitted; not sufficient proof. Require distinct entry/exit transition from previous confirmed state and version event IDs. During drive-through, do not announce arrival without dwell. In giant malls/urban canyon/metro, uncertainty not false confidence. Android guidance notes latencies of minutes and unreliable-data failure modes [27].
Example r_inner=100, r_outer=130:
- d=40, a=20 -> inside candidate; dwell required.
- d=95, a=50 -> uncertain.
- d=180, a=20 -> outside candidate; confirm with debounce.
- d=20, a=200 -> uncertain even though marker appears at destination.

Testing: replay near-boundary noise, multiple overlapping zones, fast pass, tunnel, stale point, delayed re-upload after trip finished, viewer revoked mid-trip, clock rollback, duplicate event, 2 devices per account. Compare naive d<r against robust engine, false arrivals/departures and p50/p95 latency. Validate sensor estimates against known points/ground truth; target minimum false alert rate while not suppressing genuine events.

Future accuracy R&D: simple constant-velocity Kalman filter with measurement covariance derived and calibrated from provider accuracy (project lat/lon to local ENU, account for time gaps, innovation rejection); compare raw fused output before deployment. HMM map matching on historical routes only, opt-in and licensed road data; use map matching confidence, bypass uncertain or non-road segments. Raw GNSS/PDR fusion research after baseline; dead reckoning drifts, often worsens unknown heading. Never claim a reliable indoor location on all phones. Google Smartphone Decimeter Challenge provides GNSS/IMU and ground truth [32,33]; explicitly not India-representative, verify licenses/terms, not train on participants' precise histories.

## 6. Network resilience (R3)
Separate realtime status/events from raw location history. Room alone is not encryption: use audited encrypted database or envelope encryption using Android Keystore-backed keys; exclude location DB from Android backup; redact logs. Maintain bounded queue (size/time and scope expiry). Request idempotency event UUID per device epoch, monotonic sequence, event time, receipt time, type, grant version, mode, quality/precision and permitted payload. Events ordered by event time independently from receipt order. Latest state cannot move backward in time; server does not accept unauthorized history from revoked grant. Device needs server grant/version check for remote revocation; if offline the server blocks access immediately, app drops queued data on next sync and stops once revocation learned. Local stop stops collection immediately.

HTTP POST /v1/events/batch accepts bounded array and returns per-event accepted/duplicate/rejected/expired; local queue removes only terminal outcomes, retries transient network/server errors with exponential backoff and jitter. WorkManager for deferred retries, not realtime scheduler. High-priority SOS attempts separate endpoint and TTL, do not delay behind ordinary history. Server disaster: queue/outbox recovery, backup restore testing, no automatic alert re-broadcast after expiry. No connection = no live receipt; offline storage may capture event later only with original timestamp and clear history label. Calls/SMS require actual network; optional dialer or composer is user-initiated, server SMS depends on consent/provider availability. No mesh network, carrier fallback, satellite or 112 integration claims.

Test 30s/5m/30m outages, flight mode, DNS failure, HTTP 429/500, restart, duplicate batch, late events, DB failure, token expiry, revocation and queue cap. Measure event loss ratio (authorized unexpired only), duplicates, queue delay, restoration time, payload and actual monthly data usage; prevent stale SOS appearing as current. Integrate active connection status and no “safe” labels arising from silence.

## 7. Safety journey and alert state machines (R4)
Trip: DRAFT -> ACTIVE -> ARRIVED (user confirmed or qualified geofence) / CANCELLED / OVERDUE / EXPIRED; OVERDUE may transition to arrived or cancelled. Notification escalation independent of trip state. No automatic inference of danger from missed arrival. User creates schedule and grace period, selects recipients and scope, may extend duration; scheduler checks deadline server-side even if phone offline. First notify traveller when feasible, then approved contacts with actual reason “arrival unconfirmed” and last point if authorized. No-show already exists in Life360; research opportunity = status-only workflow and transparent uncertainty.
Alert: LOCAL_CREATED -> SERVER_ACCEPTED -> PROVIDER_ACCEPTED -> DEVICE_RECEIVED (only if evidence) -> HUMAN_ACKNOWLEDGED; channel failure or expiry separate. Provider acceptance does not imply device receipt, device receipt not imply acknowledgement. FCM docs describe reporting caveats [34]. Client acknowledgements may not always be possible; show unknown. Transactional outbox generated atomically with event and grant, worker retries idempotently keyed alert+recipient+channel. Protect against notification storms; merge routine duplicates, don't suppress explicit manual SOS. Push contains minimal alert ID, not raw coordinates; app authenticates to fetch allowed details. Manual SOS, approved contacts and a 112 dial action; no promise that help is dispatched. Provide practice mode never reaching emergency services. Never interact with phone while driving/riding; user sets journey before departure, can pull over safely to interact.

Trust research [22] motivates measurable false-alarm rate, actionable explanations rather than fear-based notifications. User cancellation or contact acknowledgement does not prove person safe. Never design escalation that shares with unapproved contacts or overrides individual precision.

## 8. Motorcycle incident detection research (R5, not MVP)
Manual SOS and scheduled arrival should ship first after quality gates. Automatic incident detection is safety-critical and experimental. Literature [11–13] suggests combining inertial signals and context instead of acceleration threshold alone. Two-wheeler and phone placement differ from cars. Start offline: distinguish potholes, bumps, phone drops, normal braking, mount vibration, walking and bus/auto travel from a possible incident. Analyze orientation-invariant accelerometer/gyro features, speed trend, post-event motion with data quality; no arbitrary thresholds copied into production. Use explicit test/research consent; no dangerous rides, deliberate crashes or user stunt testing. Evaluate public datasets/simulated signals and existing professionally collected controlled data where lawful. Collect only normal journeys passively with consent; no incentives for risky maneuvers. Phone mounted motorcycle IMU dataset cannot serve as real phone crash ground truth.
- Baseline: rule-based detector using multiple independent features. Later, compare simple logistic regression/random forest, then temporal model only if enough labeled data. Split by rider/device/route/trip, not overlapping windows, prevent leakage; reserve independent held-out cohort. Report precision, recall, PR-AUC, missed cases and false alarms per 1,000 trip hours; report confidence intervals and class prevalence. Evaluate each phone position and speed/mode separately.
- Rare-event illustration: assume 1 real event in 10,000 independent candidate windows, 90% sensitivity and 99.9% specificity. Expected 0.9 true alerts and ~10 false positives; precision ~8.3%. This is hypothetical, not real rate; alert burden measured per journey/hour matters.
- Only later with expert review, independent validation and formal safety case consider “possible incident” check-in prompt and opted-in notification escalation. Do not claim crash detected, prevent harm or call emergency services automatically during prototype. No model training on personal histories by default.
- For travel classification, native transitions and user-selected mode are sufficient for MVP. Collecty [14] and Indian IIIT Sri City road dataset project [35] can inform later licensed research. Do not assume their labels cover Indian phone placements or real emergency cases.

## 9. Privacy, security and accessibility (R6)
Location traces can re-identify users [15]. Design privacy as architecture, not policy text alone:
- Grant by owner, viewer, scope, mode, precision, purpose, created/expiry/revoked and grant version. Always authorization-filter event time and current grant state; no old history exposed to new members. Viewer cannot define arbitrary geofences for status-only subject; subject approves places/rules. Avoid repeated coarse queries that triangulate exact position.
- On-device check-ins and arrival event path = minimize server raw GPS. Exact live mode server can process authorized positions; explicitly not E2E encrypted. Research alternate client-side geofence and established authenticated group encryption later; no homegrown cryptography. End-to-end encryption does not prevent authorized viewer screenshots, abuse or compromised devices.
- No persistent remote commands to enable location. Only owner can change precision, pause, re-enable or approve new viewers. Expire invite, rate limit, reauthenticate sensitive changes, block/report, revoke all sessions, neutral sharing-paused status. Audit member additions and changes visible to sharer, no punitive “user disabled permission” broadcast by default. Privacy UI usable for people at risk, no promises hiding activity on shared/compromised devices.
- Local encrypted queue and secure credential storage, backup exclude, no precise logs/crash telemetry, minimize cache TTL, remove expired/revoked data as feasible. Database retention/deletion, least privilege support, separate jobs/admin, access audit and incident response. Threat model against malicious group member, stolen device/session, leaked guest link, broken object auth, location spoofing, API replay/race, data leakage in push, and overly privileged employee. Use mobile/backend security review and test plan before release. Historical Life360 forensic paper [17] is risk lesson only.
- India-focused UX: English/Kannada/Hindi, large controls, icons plus text (not color alone), accessible labels/TalkBack and clear statuses “last update”/“arrival unconfirmed”; optional local-language audio readout only when user enables it; never record audio in background. Need usability tests for elderly and diverse adult families. User-led journey and status sharing are preferred over fear-based crime maps. Papers [18–24] support design hypotheses, not proof of acceptance in India. Keep legal review from Phase 1 for future child tracking; age 18+ pilot. No medical monitoring claims.

## 10. Research execution and release gates
### 8-week R&D sprint, not general availability schedule
| Week | Deliverable | Pass/learn decision |
|---|---|---|
| 1 | Problem interviews (10–15 commuters, 10 family adults), consent and threat model, competitor test protocol | Understand real behavior and language; no collection of home addresses |
| 2 | Kotlin location logger on own test phones, synthetic coordinates and offline trace runner | Correct timestamps/quality and permission states |
| 3 | Adaptive vs fixed sampling A/B; power and data measurement | Evaluate Pareto tradeoff; keep simpler baseline if adaptive worse |
| 4 | Geofence state machine + account grant model; synthetic replay | No stale/duplicate/unauthorized arrival, measured errors |
| 5 | Spring ingest, bounded queue, retries, stale UI, latest-state cache | Fault injection and no backward latest point |
| 6 | Scheduled journey, manual SOS, outbox, recipient acknowledgement | Practice alerts only; no dispatch |
| 7 | Localized usability and security review, 3–5 brands/device variants | Permission, privacy and accessibility comprehension |
| 8 | Pilot with 30–50 consenting adult households if gates pass | Decide iterate/stop; collect feedback without raw locations where possible |

Realistic 8-week research prototype contingent on skills/time. Rahul is learning Spring Boot and may need longer. Full product global release not implied. Build one vertical slice first, no microservices before scale evidence.

### Proposed experimental design
Minimum six devices if available (Samsung, Redmi/Poco, Vivo/iQOO, Oppo/Realme, stock Android and low-memory variant), at least two carriers, Android version variation. Paired trials same routes with matched phone profile, screen state, charging disabled, background apps held constant, rotate app order; report per-device and per-route, median/p95 and confidence intervals if sample supports. Compare Life360 and Traxl with normal permissions and similar sharing mode, no marketing claim until replicated. Route environments: open sky, dense buildings, indoor exits, tunnels/metro, stationary, normal commute, low battery, Doze/data saver, background restrictions, revoked permission and force stop. Only normal safe activities, no phone interaction while moving. Use known public checkpoints/time-marked independent logs for ground truth; no uploading real household addresses. Keep test traces synthetic or consented, strip identifiers, limit retention. State ground truth limitations.

| Metric | Initial gate / experimental target |
|---|---|
| Additional 24h battery drain | Median <=5 percentage points in matched balanced-use test; report worst device |
| Connected active trip freshness | p95 received update age <=120s in intended conditions; report time spent stale, including all outages separately |
| Arrival | >=95% labeled eligible arrivals recognized, <2 false notifications per 100 labeled journeys; track missed events and delay |
| Uncertainty | Calibration: fraction of true positions inside advertised radius; report by device/environment |
| Network recovery | All authorized, unexpired events reconcilable under replay tests; no unauthorized duplicates/backward current state |
| SOS practice delivery | >=95% recipient receipt within 30s under connected/permission-enabled controlled tests; include denominator, unknown receipt, distribution; acknowledgement separate |
| Security | Zero unauthorized-read findings in grant/membership/revocation tests; security independent review and remediation |
| UX | >=90% comprehension of stale/paused vs confirmed states in small usability sample; report sample/uncertainty |
| Product pilot | 40% week-4 active among activated adult households (hypothesis), repeated voluntary sharing; identify paid willingness |
| Automatic incident detection | No public launch until external safety review, suitable labeled rare-event evaluation and explicit false-alert burden thresholds |

Every threshold provisional, not marketing promises. If poor device classes fail, show exclusions/limitations, fix or restrict pilot scope. No real-world safety efficacy claims from use metrics.

## 11. Implementation backlog
P0: data-grant model + tests -> Android permission onboarding -> provider wrapper -> timestamp/accuracy quality -> encrypted Room queue -> ingest ACK/expiry -> latest authorized state -> status-only local arrival -> trip deadline state -> manual SOS/ack -> localized accessibility -> test harness -> secure pilot.
P1: extended optional history, expiring guest links, richer multilingual senior check-ins, map matching for recorded history, iOS parity, data-cost measurements and billing tests.
R&D P2: calibrated filtering, advanced transport classification, crash candidates, private proximity crypto alternatives, partnerships. No presumptive auto-dispatch, surveillance, crime prediction or always-on raw sensor logging. Keep earlier business report separate; this addendum refines engineering choices and adds status-only mode as first-class.

## 12. References and datasets (direct links)
1. Paek, Kim, Govindan. Energy-Efficient Rate-Adaptive GPS-based Positioning for Smartphones. MobiSys 2010; manuscript: https://www.cs.ucf.edu/~turgut/COURSES/EEL6788_AWN_Spr11/Papers/Paek-MobiSys10.pdf
2. Energy-Accuracy Trade-off for Continuous Mobile Device Location, MobiSys 2010: https://www.microsoft.com/en-us/research/publication/energy-accuracy-trade-off-for-continuous-mobile-device-location/
3. EnLoc, IEEE INFOCOM 2009: https://ieeexplore.ieee.org/document/5062218/
4. Latency, Accuracy, and Battery (LAB) Abstraction: https://www.microsoft.com/en-us/research/publication/the-latency-accuracy-and-battery-lab-abstraction-programmer-productivity-and-energy-efficiency-for-continuous-mobile-context-sensing/
5. Nakagawa et al., 2014 sensor-fused geofencing: https://doi.org/10.4108/icst.mobiquitous.2014.258038
6. Full On-Device Stay Points Detection in Smartphones for Location-Based Mobile Applications: https://www.mdpi.com/1424-8220/16/10/1693
7. Measuring the Effectiveness of the Batch Operations Energy Design Pattern (2024): https://pmc.ncbi.nlm.nih.gov/articles/PMC11598413/
8. Characterization and mitigation of urban GNSS multipath effects on smartphones: https://www.sciencedirect.com/science/article/pii/S0263224123013301
9. A Robust Adaptive Filtering Framework for Smartphone GNSS/PDR-Integrated Positioning (2026): https://www.mdpi.com/2072-666X/17/3/353
10. Newson & Krumm. Hidden Markov Map Matching Through Noise and Sparseness (2009): https://doi.org/10.1145/1653771.1653818
11. WreckWatch: Automatic Traffic Accident Detection and Notification with Smartphones: https://www.dre.vanderbilt.edu/~jules/wreckwatchj.pdf
12. A Smartphone Multi-Sensor-Fusion App for Motorcycle Crash Detection and Automatic Emergency Notification (2026, abstract accessed): https://ieeexplore.ieee.org/abstract/document/11735735/
13. Dataset on powered two wheelers fall and critical events detection: https://www.sciencedirect.com/science/article/pii/S2352340919301799
14. Dataset for multimodal transport analytics of smartphone users – Collecty: https://www.sciencedirect.com/science/article/pii/S2352340923005814
15. de Montjoye et al., Unique in the Crowd (2013): https://www.nature.com/articles/srep01376
16. Andrés et al., Geo-Indistinguishability (preprint): https://arxiv.org/abs/1212.1984
17. Family locating sharing app forensics: Life360 as a case study: https://www.sciencedirect.com/science/article/pii/S2666281722001597
18. Dereymaeker et al., Intimate surveillance of the ordinary (2026): https://doi.org/10.1093/jcmc/zmag010
19. Gupta et al., Rethinking Safe Mobility: The Case of Safetipin in India (2022): https://doi.org/10.1145/3572334.3572392 ; author manuscript https://gupta-shubhangi.github.io/Publications/Rethinking%20Safe%20Mobility.pdf
20. A Content Analysis of Personal Safety Apps: Are They Keeping Us Safe or Making Us More Vulnerable?: https://pubmed.ncbi.nlm.nih.gov/30854941/
21. Mobile Safety Alarms Based on GPS Technology in the Care of Older Adults: Systematic Review: https://pmc.ncbi.nlm.nih.gov/articles/PMC8546532/
22. Check or reject? Trust and motivation development in app-based warning systems: https://www.sciencedirect.com/science/article/pii/S092575352400314X ; https://doi.org/10.5281/zenodo.14279397
23. Designing Mobile Interfaces for Novice and Low-Literacy Users: https://www.microsoft.com/en-us/research/publication/designing-mobile-interfaces-for-novice-and-low-literacy-users/
24. Abusability of Automation Apps in Intimate Partner Violence, USENIX 2025: https://www.usenix.org/conference/usenixsecurity25/presentation/zhang-shirley
25. First Impressions on the State of Cellular Data Connectivity in India: https://www.cse.iitb.ac.in/~vinayr/papers/a12-koradia.pdf
26. Android Activity Recognition transitions: https://developer.android.com/develop/sensors-and-location/location/transitions
27. Android Geofencing: https://developer.android.com/develop/sensors-and-location/location/geofencing
28. Android foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types
29. Android optimize location scenarios: https://developer.android.com/develop/sensors-and-location/location/battery/scenarios
30. Android Power Profiler: https://developer.android.com/studio/profile/power-profiler ; https://developer.android.com/topic/performance/power/battery-historian.html
31. Android Location API accuracy and time: https://developer.android.com/reference/android/location/Location
32. Google Smartphone Decimeter Challenge public dataset: https://www.kaggle.com/competitions/smartphone-decimeter-2023/data
33. Institute of Navigation competition: https://www.ion.org/gnss/googlecompetition.cfm
34. Firebase message delivery documentation: https://firebase.google.com/docs/cloud-messaging/understand-delivery
35. IIIT Sri City EIDS lab / SIDDI India road dataset project: https://iiits.ac.in/research/research-groups/edge-intelligence-and-distributed-systems-eids-lab/

Decision: proceed to adult-consent-first R&D prototype, prioritize status-only and reliable manual SOS. Do not label experimental algorithms as proven or make medical/emergency efficacy claims.
