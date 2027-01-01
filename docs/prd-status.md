# WithFam implementation audit

Android pilot uses Firebase Authentication and Firestore. Spring remains a separate local test server. Partial means some code exists, with acceptance work outstanding. No production release gates have passed. See [local test procedure](phase-1.md).

| PRD | Requirement | State | Evidence or remaining work |
|---|---|---|---|
| FR-01 | Authentication via managed OIDC/email verified sign-in; optional verified phone later | Partial | Verified Firebase email and password. Recovery UI and device session management remain. |
| FR-02 | Adult eligibility and consent notice | Partial | Device-local adult declaration only. Review notice, eligibility and withdrawal. |
| FR-03 | Group creation, invite and acceptance | Partial | One-use invites work. Add cancellation, preview and rate limits. |
| FR-04 | Explicit individual sharing grants | Partial | Per-viewer exact access. Add purpose records and approximate scope. |
| FR-05 | Pause/revoke/block/leave | Partial | Circle Management shipped (admin rename, remove member, transfer admin, leave/dissolve circle, stop/revoke). Add block/report and durable offline revocation retry. |
| FR-06 | Manual check-in | Changed | "I’m OK" reserved for SOS resolution and wired into the Safety tab. |
| FR-07 | Status-only geofence | Done (v1.1 W3) | **`Places only (no live pin)`** switch in Settings (`StatusOnlyStore`). Skips live coordinate upload in `LiveLocationService` while keeping saved-place arrivals active. |
| FR-08 | Owner-initiated live and temporary sharing | Partial | Explicit ongoing and temporary sharing. Validate process recovery and distribution policy. |
| FR-09 | Approximate sharing | Partial | Honest `~1 km` Bubble privacy mode shipped (deterministic `0.01°` cell, strips speed/heading/travel, circle-wide + per-member admin switches, `1/3/6 h` timer, SOS overrides Bubble). Add auto-Bubble privacy zones (FR-57). |
| FR-10 | Map/status views | Partial | Fullscreen Mappls default (Mapbox switchable), teardrop pins with battery/charging badge & animated travel mode WebPs, self-only tapering compass beam, accuracy rings, Bubble ~1 km circle, full address, eLoc copy, traffic ETAs, and Google Maps directions for others. Add accessible map alternatives. |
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
| FR-25 | Localization/accessibility | Partial (v1.1 W3) | Extended 5-language table (`TravelLanguage.kt`: English, Kannada, Hindi, Tamil, Telugu) across Safety, Check-In, Places-only, Invites, and Safety Reset. Accessibility audit pending. |
| FR-26 | Account/device/security management | Pending | Device list, session removal and recovery. |
| FR-27 | Privacy export/deletion/grievance | Done (v1.1 W6) | In-app **`Export my data (JSON)`** + **`Delete account & data`** (`Settings → Personal details`) + live web deletion page (`https://withfam-ec54d.web.app/delete-account/`). |
| FR-28 | Abuse reporting and support | Pending | Reporting, support policies and abuse triage. |
| FR-29 | Admin operational console | Pending | Restricted operations console. |
| FR-30 | Data lifecycle | Partial | Firestore latest point per grant with 15-minute read cutoff and deletion on successful stop. Add scheduled deletion and audit. |
| FR-31 | Service status / practice | Partial | Practice Mode toggle and clear "Honest safety limits" card in Safety tab. Add live service status page. |
| FR-32 | Store/privacy policy | Partial (v1.1 W5) | Removed `READ_CONTACTS` (system Contact Picker), added Android 12+ `data_extraction_rules.xml`, AES-256-GCM `WithFamCrypto`, encrypted `NearbyDiskCache`, and hosted Privacy Policy (`/privacy/`). Play Console forms & demo video remain. |
| FR-33 | Paid subscription | Deferred | Subscription. |
| FR-34 | Guest link for user-initiated trip | Done (v1.1 W5) | **`wfGuestLinks/{token}`** rules deployed + 128-bit expiring (`1/3/6 h`), revocable links on **Safety** + zero-tracking web viewer at `https://withfam-ec54d.web.app/trip/<token>` (`noindex, nofollow`). |
| FR-35 | Advanced senior mode | Deferred | Senior experience. |
| FR-36 | Multiple groups and optional extended history | Partial (v1.1 W4) | `MultiCircleStore` + **`Your circles`** directory card in **Manage circle** keeping single-circle security scope explicit. Full cross-circle switching & extended history remain. |
| FR-37 | iOS | Deferred | iOS. |
| FR-38 | Crash/fall candidate research | Research | Off-by-default rule baseline `CrashCandidateDetector` + `IncidentModelAdapter` + `research/README.md` with public datasets/TFLite refs. No validated model bundled. |
| FR-39 | Better route visualization / transport mode | Research | Local travel estimates, manual ride mode, opt-in encrypted speed and coverage summary. Field validation pending. |
| FR-40 | External partnerships | Research | Partnerships. |
| FR-41 | Human Alert Acknowledgement (`"I’m checking on them"`) | Done (v1.1 P0) | Shipped `acks` subcollection (rules deployed to `withfam-ec54d`), `FamilyModel.ackAlert`, live observer & **`I’m checking on them`** UI on Safety tab. |
| FR-42 | Nearby Quota Resilience & Google Maps Fallback | Done (v1.1 P0) | 45 min disk cache per ~500 m cell, stops fallback calls on `403`, honest quota message + **Search in Google Maps** pill (verified live on `emulator-5554`). |
| FR-43 | Offline SMS SOS Fallback | Done (v1.1 P0) | Pre-filled `ACTION_SENDTO` SMS on Safety, SOS Ready & SOS Active with last GPS, Maps link, time, battery % & saved vehicle plate. |
| FR-44 | Last-Seen Context Label | Done (v1.1 P0) | `formatLastSeenContext` shows honest battery/paused/place context on stale rows (never calls silence "safe"). |
| FR-45 | Passenger vs Driver Trip Toggle | Done (v1.1 P0) | **`I was a passenger`** switch in `TripDetailScreen` excludes bus/auto/metro/passenger rides from Driving habit stats. |
| FR-46 | Cab / Auto Safety Card | Done (v1.1 P1) | Local encrypted `VehicleSafetyStore` dialog on **Safety** attached automatically to offline SMS SOS drafts. |
| FR-47 | Safety Check-In Timer ("Walk With Me") | Done (v1.1 P1) | Local encrypted `15 / 30 / 60 min` timer on **Safety** with live `MM:SS` countdown, `I’m safe`, and instant SOS escalation prompt on expiry. |
| FR-48 | Route Deviation Gentle Nudge | Done (v1.1 W3) | Pure-Kotlin `RouteDeviationDetector` (cross-track distance, accuracy ≤ 50 m, ≥ 2 consecutive fixes) wired into active `ArrivalTimer` trips in `JourneyTools.kt`. |
| FR-49 | Quick SOS Widget & Quick Settings Tile | Partial (v1.1 P1) | Android Quick Settings tile `WithFamSosTileService` jumps directly to **SOS** from any screen (Android 14+ safe). Home-screen widget optional later. |
| FR-50 | Fake Incoming Call Deterrent | Done (v1.1 P1) | Local-only `FakeCallScreen` (`Amma` / `Dad` / `Home` / custom, `Now` or `In 10 s`, ringtone + vibrate, Mute/Speaker, zero network/recording). |
| FR-51 | Daily Parent Check-In (Senior Mode) | Done (v1.1 W3) | **`Good morning · I’m OK`** card on Safety (`DAILY_OK` circle event + rules deployed) with optional larger **`Senior daily check-in`** switch in Settings. |
| FR-52 | Encrypted Emergency & Medical ID Card | Done (v1.1 P1) | Local Keystore-encrypted `MedicalIdStore` dialog on **Safety** + shortcut to Android native **Lock Screen Medical Info**. |
| FR-53 | Muted Phone Help (Find My Device Guidance) | Done (v1.1 P1) | Honest **`Phone on silent?`** helper card in `MemberDetailOverlay` linking to Google **Find My Device (`Play Sound`)**. |
| FR-54 | One-Tap Safety Reset | Done (v1.1 W3) | **Safety reset** in Settings (`Pause & revoke` or `Reset & sign out`): stops sharing, revokes outgoing access, clears Ride card & timer, enables Places only. *(Biometric lock omitted per user request.)* |
| FR-55 | Invite Preview, Revocation & Pause Invites | Done (v1.1 W3) | Join preview (`Preview circle`), **`Cancel this code`** revocation on `InviteScreen`, and admin **`Pause new invites`** switch on `CircleManagementScreen` (enforced in `firestore.rules`). |
| FR-56 | Hold-to-Release SOS + Optional Duress PIN | Done (v1.1 W4) | Salted SHA-256 **4-digit Cancel PIN + optional silent Duress PIN** wired into `SosScreen` countdown cancel with honest coercion-limit notice. |
| FR-57 | Automatic Privacy Zones (Auto-Bubble) | Done (v1.1 W4) | **`Auto-Bubble zones`** chip selector inside **Manage circle → Bubble privacy** (`AutoBubbleStore`). |
| FR-58 | "Read This to 112" Multilingual Landmark Card | Done (v1.2 R4) | High-contrast **`Read to 112`** card inside `SosScreen` Active stage with 5-language switcher (`EN/KN/HI/TA/TE`), nearest saved place, GPS ±accuracy & saved vehicle plate. |
| FR-59 | Android 16 Live Updates (`ProgressStyle`) | Planned (v1.2 R3) | Pinned single-card progress notification + status bar chip for active journeys & Safety Check-In timers. |
| FR-60 | Native Theft Protection Guidance | Planned (v1.2 R3) | Link in **Settings → Privacy & safety** to Android 15/16 Theft Detection Lock & Offline Device Lock (zero extra permissions). |
| FR-61 | Optional 24 h Owner-Only Trip Breadcrumb Trail | Planned (v1.2 R3) | Local encrypted 24 h rolling history toggle (addresses Apple Find My's #1 request without cloud retention). |
| FR-62 | Opt-In Remote Ringer ("Ring my phone") | Done (v1.2 R4) | Owner opt-in switch (OFF by default) in **Settings → Privacy & safety** (`RemoteRingerStore`), single-target `RING_PHONE` event + 60 s cooldown + 2 min freshness + 30 s auto-stop with **Stop ringing** action (`MemberSheet.kt`, `WithFamMessagingService.kt`, `FirebasePushRelay.kt`, `firestore.rules`). |
| FR-63 | One-Tap "On my way home" Status | Done (v1.2 R4) | Calm **`On my way home`** pill on **Safety** (`ON_MY_WAY` event + rules + relay push) inspired by EveryoneHome. |

## Release gates

NFR-01 through NFR-14 remain unverified. Prioritize authorization and retention review, encrypted transport, physical device battery and freshness trials, outage and reboot recovery, accessibility, alert receipt drills and operational readiness. Emulator results do not establish availability, accuracy or battery guarantees.

## Saved-place pilot checks

Test a stop well inside a circle place with location sharing active. Three or more fixes must span at least 20 seconds with gaps of at most 15 seconds. Each must be at most 10 seconds old, have accuracy of 25 m or better, and fall within 15 m of the first fix. Distance plus accuracy must fit inside 70% of the radius. Available speed must be at most 0.8 m/s. Other eligible entries and departures use the 90-second dwell. Uncertain fixes reset dwell. These thresholds need field validation, particularly stops in traffic near Home.

Compare the Android WithFamArrival publish duration with Firestore dispatchedAt minus created. Check deliveredTokens separately. A successful send to FCM does not prove display on a phone. Compare device and server timestamps only after checking clock skew. Repeat with the receiving phone locked and the relay active.
