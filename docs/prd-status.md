# WithFam implementation audit

Android pilot uses Firebase Authentication and Firestore. Spring remains a separate local test server. Partial means some code exists, with acceptance work outstanding. No production release gates have passed. See [local test procedure](phase-1.md).

| PRD | Requirement | State | Evidence or remaining work |
|---|---|---|---|
| FR-01 | Authentication via managed OIDC/email verified sign-in; optional verified phone later | Partial | Verified Firebase email and password. Recovery UI and device session management remain. |
| FR-02 | Adult eligibility and consent notice | Partial | Device-local adult declaration only. Review notice, eligibility and withdrawal. |
| FR-03 | Group creation, invite and acceptance | Partial | One-use invites work. Add cancellation, preview and rate limits. |
| FR-04 | Explicit individual sharing grants | Partial | Per-viewer exact access. Add purpose records and approximate scope. |
| FR-05 | Pause/revoke/block/leave | Partial | Stop and revoke. Add leave, block and durable offline revocation retry. |
| FR-06 | Manual check-in | Changed | "I’m OK" reserved for SOS resolution and wired into the Safety tab. |
| FR-07 | Status-only geofence | Pending | Local place evaluation without coordinate upload. |
| FR-08 | Owner-initiated live and temporary sharing | Partial | Explicit ongoing and temporary sharing. Validate process recovery and distribution policy. |
| FR-09 | Approximate sharing | Pending | Coarsen before transmission with a stable privacy region. |
| FR-10 | Map/status views | Partial | Fullscreen Mappls default (Mapbox switchable), teardrop pins with battery badge, live compass cone, accuracy rings, full address, coordinates, and Google Maps directions for others. Add accessible map alternatives. |
| FR-11 | Location permission/health | Partial | Dedicated owner-only Location Health card with permissions, battery saver, last fix age, and Android settings shortcut. Add push delivery diagnostics. |
| FR-12 | Adaptive profile | Partial | Fused location with platform fallback, motion classification, optional activity transitions, native geofence hints, battery and temporary SOS profiles. Measure real-device power and freshness. |
| FR-13 | Quality validation | Partial | Age, accuracy and jump rejection. Add clock and spoofing tests. |
| FR-14 | Offline queue | Partial | Old encrypted status queue only. No live point replay or durable sync. |
| FR-15 | Saved places | Partial | Local place store and shared Firestore places. The sharing service subscribes to the circle’s place changes. Review per-person approvals and deletion cascade. |
| FR-16 | Arrival/departure rule engine | Partial | Pure-Kotlin `ArrivalEngine` (PRD §10.3 dwell + hysteresis + cycle dedupe) with unit tests. LiveLocationService evaluates saved places in the background. Run labeled trip trials and check restart deduplication. |
| FR-17 | Planned journey | Partial | Encrypted local `Journeys` tab (destination, duration, status-only/live mode, extend, confirm arrival, cancel). Add server-backed trip sharing grants. |
| FR-18 | Unconfirmed arrival | Partial | Local deadline+grace overdue state showing "Arrival not confirmed by <time>". Add durable server scheduler for offline phones. |
| FR-19 | Journey history | Pending | Scoped trip history and retention. |
| FR-20 | Manual SOS | Partial | Floating SOS pill on map + Safety tab with deliberate confirmation, Practice/Real separation, and "I’m OK" resolution. Cloud relay deployed. Verify device display and host uptime. |
| FR-21 | Alert delivery/ack | Partial | Foreground Firestore alerts and an InstaBox FCM relay exist. Verify relay availability, retries, device receipt and human acknowledgements. |
| FR-22 | Emergency call action | Partial | User-operated 112 dialer (`ACTION_DIAL`) and WhatsApp drafts and encrypted manual contacts in Safety tab and Member Detail sheet. |
| FR-23 | Battery/status (optional) | Partial | Opt-in battery percentage switch on grants + pin badge + pure-Kotlin `BatteryHealth` classifier. Add coarse-bucket mode and explicit timestamp disclosure. |
| FR-24 | Notifications | Partial | Local tracking notification. Add push, settings and delivery diagnostics. |
| FR-25 | Localization/accessibility | Partial | English only. Add Hindi, Kannada and accessibility tests. |
| FR-26 | Account/device/security management | Pending | Device list, session removal and recovery. |
| FR-27 | Privacy export/deletion/grievance | Pending | Export, deletion and grievance channels. |
| FR-28 | Abuse reporting and support | Pending | Reporting, support policies and abuse triage. |
| FR-29 | Admin operational console | Pending | Restricted operations console. |
| FR-30 | Data lifecycle | Partial | Firestore latest point per grant with 15-minute read cutoff and deletion on successful stop. Add scheduled deletion and audit. |
| FR-31 | Service status / practice | Partial | Practice Mode toggle and clear "Honest safety limits" card in Safety tab. Add live service status page. |
| FR-32 | Store/privacy policy | Pending | Distribution review, privacy policy and store disclosures. |
| FR-33 | Paid subscription | Deferred | Subscription. |
| FR-34 | Guest link for user-initiated trip | Deferred | Guest links. |
| FR-35 | Advanced senior mode | Deferred | Senior experience. |
| FR-36 | Multiple groups and optional extended history | Deferred | Multiple circles and extended history. |
| FR-37 | iOS | Deferred | iOS. |
| FR-38 | Crash/fall candidate research | Research | Off-by-default rule baseline `CrashCandidateDetector` + `IncidentModelAdapter` + `research/README.md` with public datasets/TFLite refs. No validated model bundled. |
| FR-39 | Better route visualization / transport mode | Research | Local travel estimates, manual ride mode, opt-in encrypted speed and coverage summary. Field validation pending. |
| FR-40 | External partnerships | Research | Partnerships. |

## Release gates

NFR-01 through NFR-14 remain unverified. Prioritize authorization and retention review, encrypted transport, physical device battery and freshness trials, outage and reboot recovery, accessibility, alert receipt drills and operational readiness. Emulator results do not establish availability, accuracy or battery guarantees.

## Saved-place pilot checks

Test a stop well inside a circle place with location sharing active. Three or more fixes must span at least 20 seconds with gaps of at most 15 seconds. Each must be at most 10 seconds old, have accuracy of 25 m or better, and fall within 15 m of the first fix. Distance plus accuracy must fit inside 70% of the radius. Available speed must be at most 0.8 m/s. Other eligible entries and departures use the 90-second dwell. Uncertain fixes reset dwell. These thresholds need field validation, particularly stops in traffic near Home.

Compare the Android WithFamArrival publish duration with Firestore dispatchedAt minus created. Check deliveredTokens separately. A successful send to FCM does not prove display on a phone. Compare device and server timestamps only after checking clock skew. Repeat with the receiving phone locked and the relay active.
