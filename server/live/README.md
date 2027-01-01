# WithFam live location pilot

The pilot is paused as of 0.6.28. All current APKs use Firestore only.
The pilot client and its test certificate are archived under android-pilot
outside the Android build. Debug versions 0.6.26 and 0.6.27 used both paths.
Run pause.sh as root to disable the gateway and retain normal point expiry.
The remaining instructions describe the pilot while enabled.

## Pilot architecture
 Firebase Auth remains the identity provider.
Firestore is authoritative for circle membership, sharing grants and Bubble status.
The existing FCM relay, timers, power state and alerts continue to use Firestore.
The app posts current fixes independently to both services. Older APKs receive
Firestore updates only. No historical import runs.

Run one process on 127.0.0.1:8094. WebSocket subscriber events are local to
the process. Each owner/viewer pair has at most one PostGIS point. The server
checks the Firebase token, then reads the grant and membership under that
token with Firestore REST before accepting or delivering coordinates.
An active Bubble suppresses the Azure path. The service excludes points aged
15 minutes or more and runs cleanup every minute. No battery or phone data
is stored in PostgreSQL. Revocation blocks subsequent reads, with physical
cleanup on the normal schedule. The pilot adds Firestore reads per fix.
Measure these before expanding the test.

## Azure test host

Requires nginx, PostgreSQL 14 with PostGIS 3, python3-venv, a system user
withfamlive and a matching LOGIN role using local peer authentication.
Keep both PostgreSQL and the Python service bound to loopback. As an admin
create database withfam_live owned by postgres and enable extension postgis
there. Place the source files in /opt/withfam-live owned by root. Run there:

    python3 -m venv venv
    venv/bin/pip install -r requirements.txt
    bash setup.sh
    sudo -u withfamlive venv/bin/python test_live.py

The test uses random synthetic pairs and a separate in-process HTTP listener.
Only live.crt belongs in android/src/main/res/raw/withfam_test.crt. Keep
live.key on the server. The debug client resolves withfam-live.test directly
to the test VM and trusts only the pilot certificate for that client.
Rotate both ends before expiry. Use a registered hostname and managed TLS
before production. Keep a single worker until a cross-worker event bus exists.

Check systemctl status withfam-live and GET /wf-live/health. For rollback use pause.sh and the Firestore-only APK.
