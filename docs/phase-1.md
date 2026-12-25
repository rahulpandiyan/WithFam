> Historical emulator notes for the Spring prototype. The current Android client uses Firebase. See [two-phone setup](two-phones.md). Running the local Spring server does not configure the phone build.

# Android family map · local development

The Map tab shows authorized family members. Joining a circle alone never
shares a point. The previous manual check-in client is retired. Reserve
“I’m OK” for a future SOS resolution flow. No emergency alerts are sent.

## Run locally

```bash
# Server tests + Android build (no Docker needed; H2 in tests)
./gradlew :server:test :android:testDebugUnitTest :android:assembleDebug

# Real Postgres/PostGIS (production-shaped)
docker compose -f infra/docker-compose.yml up -d
WITHFAM_TEST_IDENTITY=true ./gradlew :server:bootRun
```

## Android emulator proof

The debug client connects to the host loopback via `10.0.2.2:8081`. Use only
synthetic names. Restarting this in-memory server invalidates test profiles,
memberships and sessions. The app returns to setup after an unauthorized response.

```powershell
.\gradlew.bat :server:bootRun --args="--spring.profiles.active=local"
# In a second terminal with an emulator running
.\gradlew.bat :android:installDebug
```

1. Create two synthetic adult profiles on separate Android emulators.
2. Open Family, create a circle, copy the invitation and join on the second emulator.
3. On the sender choose the intended viewer, choose ongoing or one-hour sharing and allow notifications and precise GPS.
   Use only simulated coordinates. Send a new fix from emulator location controls.
4. The viewer can open Map without GPS permission. Tap a member to center.
   After two minutes the pin is last known. After 15 minutes it disappears.
5. Remove access on the sender and refresh the viewer. Offline stops remain
   pending until the server confirms. The app polls every 15 seconds while open.

## Background sharing test

An explicit grant starts a user-visible location foreground service while the
activity is open. Press Home on the sender. Send a simulated GPS fix, then
another after 75 seconds. Verify a later observation on the viewer and stop
using the WithFam notification. Refresh to verify removal. A failed stop
request is saved for retry when the app next opens. Swiping away the task leaves the visible service running. Ongoing grants
can be restored after a system restart with all-time permission, explicit
device enrollment and successful server revalidation. Android force-stop
requires reopening. Offline startup may require manual resume. The temporary
option never upgrades to ongoing automatically. A viewer can show their own
position locally without creating an outgoing grant. Map tiles disclose the
viewed area to OpenStreetMap.

Android 12+ requests the platform fused provider when available. Older
devices use GPS. Initial acquisition requests high accuracy every 15 seconds.
After a usable fix the target is balanced power at 60 seconds, 180 seconds
in power saver or at 20% battery or below. Three still samples increase
those intervals to five and ten minutes. These are requests, not guarantees.
An overdue fix triggers up to 25 seconds of high accuracy, then a three-minute
backoff if no usable point arrives. The client skips observations dated before
consent or local start. Stationary pins may show last known between updates.

Reject fixes older than 90 seconds, clock anomalies, non-increasing elapsed
time, accuracy estimates over 75 m and jumps above 75 m/s after subtracting
both accuracy estimates. Suppress small changes until a heartbeat or a clear
accuracy improvement. Test thresholds on physical devices before pilot use.
Compare matched stationary, walking and vehicle sessions against fixed 60 s
requests, recording battery change, accepted fix age, gaps and known-point error.

Compose draws the map and accuracy circles.
OpenStreetMap receives requests for visible tiles. This local
test build uses HTTP and in-memory data. Do not use actual household locations.
Physical-device power and accuracy benchmarks, production authentication,
approximate mode, journey tracking and SOS remain future work.
