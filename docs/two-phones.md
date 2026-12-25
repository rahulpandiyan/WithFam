# WithFam Android pilot on two phones

Use the same WithFam pilot APK on two Android 8 or newer phones. This is a private test signed with the development machine’s debug certificate. Keep it within your test group. The pilot connects directly to the Firebase project named withfam-ec54d. Neither a running laptop nor a shared Wi-Fi network is needed.

## Connect two consenting adults

1. Install the APK on each phone. If Android asks, allow installation for the file manager you used, then turn that permission off after installation. Use automatic date and time on both phones.
2. On each phone choose **Create a new account**. Use a different working email address per person. Enter a display name, choose a unique password and confirm adult eligibility. Open the verification email, check spam if needed, and return to sign in. Signing in with an unverified address requests another email.
3. On phone A open **Family**, create one circle, and tap **Create invitation**. Send that code privately to person B. It expires after seven days or one use.
4. On phone B open **Family**, paste the code into **Invitation code** and tap **Join circle**. Do not create a second circle. The pilot supports one circle per account and has no leave or merge UI yet.
5. On both phones tap **Refresh** and check the other person’s name. Each person must separately choose **Share until I turn it off** or the temporary option. Precise location and notifications must be enabled for publishing. To support recovery after a restart, select **Allow all the time** in Android location permissions when offered. Each person can decline sharing.
6. On **Map**, enable **Show my location on this phone** if prompted. Blue is you. Select **Show all** or tap a member to focus. Your own marker alone does not send your location to a family member.

## Verify across networks

Turn off Wi-Fi on one phone and use mobile data. Leave the other phone on Wi-Fi. With both online and GPS available, wait for a reliable fix. Check the name, update age and accuracy on each map. Close the sender’s task and confirm a later fix appears on the other phone. Test only when safe and stationary. Stop from the sender’s notification or map, then refresh the other phone and verify the marker disappears.

Update both phones. The visible app listens for Firestore changes. Markers interpolate between confirmed fixes for up to nine seconds and stop at the latest fix. The member row reports the measured fix, including available speed and direction. Recent means up to 45 seconds old. Delayed means 46–120 seconds. Android's geocoder may receive coordinates to look up a street or locality. Profile thumbnails are visible to the circle. Battery percentage is off by default and can be enabled per viewer in Family.

In Location Health, optionally allow motion detection. Test both permission outcomes. When sharing is active, Play Services activity transitions and up to 100 saved-place geofences (with background location access) can prompt a location check. A hint alone cannot start sharing or confirm a place. Android shows the foreground service notification while sharing.

Requested intervals are 60 seconds walking, 15 seconds for fast movement or approaching a place, 10 seconds during strong arrival confirmation and five minutes after three still samples. Battery saver or 20% charge or less normally slows sampling to three to ten minutes. Pending transitions may request 30 seconds. A confirmed real SOS requests 10 seconds for up to two minutes only during existing sharing. Resolving ends the boost. Practice does not change sampling. Check visibility and Stop sharing on a locked test phone, and measure actual battery consumption against the prior APK under matched conditions. A stationary phone may wait several minutes between updates. A fix older than two minutes is last known. A point older than 15 minutes is hidden. Check location services, automatic time, network, notification permissions and battery restrictions if updates stall. Android force-stop requires reopening the app. An offline stop ends local sampling, but access removal needs server confirmation. Reopen WithFam online to retry.

## Data and release limits

Firebase Authentication holds account information. Firestore in Mumbai holds membership, invitations, sharing permissions and the latest precise fix per sharing relationship. The rules restrict location reads to the authorized viewer, require verified email and reject stale uploads. The latest fix is overwritten on update and deleted on successful active grant removal. Expiry blocks reads but is not automatic data deletion. OpenStreetMap receives tile requests for the viewed area. There is no emergency dispatch, account deletion UI, independent security review or physical-device reliability certification in this build.

## Developer verification

Build with `./gradlew :android:assemblePilot :android:testDebugUnitTest` using the matching untracked android/google-services.json. The Firebase deployment config and access rules are in firebase.json and firestore.rules. Firebase CLI 16.0.1 was used. Run the rules suite only against the local demo emulator.

```powershell
npm.cmd install --prefix build/rules-test @firebase/rules-unit-testing firebase
Copy-Item contracts/firestore.test.mjs build/rules-test/test.mjs
npx.cmd firebase-tools emulators:exec --only firestore --project demo-withfam "node build/rules-test/test.mjs"
```

## Pilot notification relay

The active relay is a systemd user service on InstaBox. The laptop copy must stay off to avoid duplicate sends. Run `systemctl --user status withfam-relay` and `curl -fsS http://127.0.0.1:8082/v1/push/health` on the VM. Both enabled and active must be true. A paused VM cannot deliver new events until it wakes, and alerts expire after five minutes. Check runtime and auto-pause in the provider dashboard. Automatic restart after a process exit cannot wake a paused host.

Build with `.\gradlew.bat :server:test :server:bootJar`. Install server/build/libs/server.jar as ~/withfam-relay/relay.jar and infra/withfam-relay.service in ~/.config/systemd/user/. Keep the private service account JSON outside the repository at ~/withfam-relay/credentials.json with mode 0600 in a 0700 directory. The relay profile binds only to loopback, excludes SQL and the application API, and needs no public port. Run `systemctl --user daemon-reload` and `systemctl --user restart withfam-relay` after updating. Keep only one instance running.

The dedicated account uses a custom role with datastore.entities.get, datastore.entities.list, datastore.entities.update and cloudmessaging.messages.create. These permissions apply at project scope. Restrict VM login access and rotate credentials if compromised. Verify sends with dispatchedAt and deliveredTokens and check actual display on a recipient phone. Partial multicast failure still needs device-specific retries.

## Safety tab

Add, edit, or remove a trusted contact using an international number. Entries are encrypted on this phone and cleared at sign-out. Test WhatsApp and WhatsApp Business with a consenting recipient. Review the draft before sending. WhatsApp contacts are separate from circle SOS. No location is inserted into WhatsApp. The driving monitor uses recent measured speed from active sharing only. Two readings at or above 20 km/h within 45 seconds suggest vehicle travel. The peak resets on slow or unreliable samples and gaps. Driver identity, collision inference, and automatic emergency dispatch are unsupported.
