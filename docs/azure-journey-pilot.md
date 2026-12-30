# WithFam test deployment and journey checks

The Android client continues to authenticate with Firebase and sync with Firestore. Azure runs the Spring Boot relay profile in infra/withfam-azure.service. The SQL and test identity profiles are off. The Java service accepts loopback connections only. No public API port, nginx changes, or client endpoint changes are required.

## Azure operations

The unit is withfam-relay.service, the app is /opt/withfam/relay.jar and the service reads a root-owned group-readable credentials.json in the same directory. Keep that file and SSH private keys out of the repository. Run these checks on the VM.

    systemctl is-enabled withfam-relay
    systemctl show withfam-relay -p ActiveState -p NRestarts -p MemoryCurrent
    curl -fsS http://127.0.0.1:8082/v1/push/health
    sudo journalctl -u withfam-relay --since "15 minutes ago" --no-pager

Both enabled and active should be true. This checks the Firestore subscription. It does not verify that any particular handset received a push. Run one relay at a time. The previous InstaBox service is disabled. Its older build cannot schedule timers. Rotate the dedicated service account key when retiring that host.

## Automatic checks from 0.6.25

Enable Automatic arrival checks in Driving once. Background location sharing and an internet connection are required. No new location permissions or sensor subscriptions are added. Each trip must be in motion and at least 300 metres long. The current route must be approaching a single saved place with two matching completed journeys, or one plus an established arrival window for this account. A learned window can extend the deadline to avoid early alerts. Uncertain matches skip scheduling. Existing timers take priority. A local notification links to Driving for review and cancellation. Switching off automation affects future checks. Cancel an active timer separately.

## Journey testing

1. Sign in on two test devices in one circle with at least one saved place. Allow notifications. Pick a place outside the starting area in Driving > Set a one-time check.
2. Choose 15, 30, 60 or 90 minutes. The detected motorcycle or bicycle mode and local night hours (19:00 to 06:00) shorten the normal ten-minute grace to five minutes. You do not need to select these.
3. Check that the timer is shown before leaving the app. The cloud records a place ID, owner, circle and final alert deadline. It does not receive a route or vehicle choice from the timer. One timer per account is supported. Arrival events from background sharing clear a matching timer. With tracking disabled or in battery reserve, confirm manually. A successful manual confirmation or cancellation clears the timer. This does not send a separate arrival message.
4. On an isolated test circle, close the app after setting the timer. Verify other members get an unconfirmed arrival reminder at the deadline. An offline phone cannot confirm arrival until reconnected. A notification already handed to FCM cannot be recalled. On relay restart, pending timers are restored, with a 15-minute limit for late reminders.
5. Under Driving > Correct a trip, label two different recorded trips on the same corridor. The local matcher requires at least 600 metres, start points within 150 metres, a past route point within 100 metres and comparable peak speeds. Conflicting labels abstain. It uses the last 30 days of local history. Disable or clear learning under Crash detection. Old summaries already shared with the circle are unchanged.
6. In Settings, enable low data usage. Automatic route lookup and optional route POIs are suppressed. Routine uploads are spaced by at least 30 seconds with exceptions for state changes, active safety bursts and SOS. After a validated network returns, the service requests a fresh sample when permitted. No old route is replayed as live.
7. Language selection covers the four navigation tabs, journey controls and parts of settings and safety. The rest of the interface and server notifications still use English. Have native speakers review translations on small screens.

Use two test handsets to measure battery consumption, stale-point recovery and delivery timing before treating the pilot as reliable. An overdue check is not a crash diagnosis or a call to emergency services.
