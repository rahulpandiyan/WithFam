# WithFam 0.6.22 travel and power review

## What families see

During active sharing, an unplugged phone below 15% enters reserve. The owner receives a reminder and Android shows a paused status. Routine GPS, geofences, movement triggers and the three-sensor burst stop. SOS and an active ride safety check take priority. The app keeps the foreground service and battery receiver alive. Charging or recovering to 15% restores sampling for active grants only. The phone's global location setting stays unchanged. Saved-place crossings may be missed during a pause.

The existing low (20%) and critical (10%) warnings remain. Crossing below 15% also produces a per-viewer battery event, including a jump straight to critical. CheckInApi.sendPower compares the persisted reading in a transaction, avoiding duplicate circle-wide messages on restart. Recipients must have active sharing and battery access. Notification permissions, internet and a running relay are needed. The revised server message warns that updates may pause, since the receiver cannot determine whether a safety check is active. The server change is local pending rollout. No real family notifications were triggered for testing.

The member sheet clears stale routing and traffic after two minutes, retains a last-update timestamp and flags low power when known. Reverse geocoding is reused within roughly 50 m cells. This reduces calls during jitter but can delay an address change near adjacent streets. The map pin still uses the actual fix.

## Evidence and reproducibility

Run python research/train_v2.py --evaluate-only from the project root with build/trips.npz and build/uci-har.zip. The experiment uses [QROWD](https://github.com/QROWD/QROWD_TMD) and 132 training windows from [UCI HAR](https://archive.ics.uci.edu/dataset/240/human+activity+recognition+using+smartphones). No family traces were used. QROWD bicycle and e-bike are grouped, with no motorcycle class. The evaluation set has 3,115 windows from seven participants including just 99 bicycle windows. The numbers below describe offline experiments, not the installed end-to-end app.

| Forest trained on 20,756 windows | All-window grouped accuracy | Coverage at 0.8 | Cycling F1 among retained windows |
|---|---:|---:|---:|
| Five classes then grouped | 91.1% | 79.5% | 0.43 |
| Three groups directly | 88.3% | 72.8% | 0.41 |

The three-group candidate won on validation macro F1 but lost coverage. No model weights were replaced. Repeated experiments on a known test split need a new independent cohort before release.

Run python research/india_bus.py after placing the [Verma, Ghosh, Ganguly, Mitra and Chakraborty public bus archive](https://data.mendeley.com/datasets/92yrxtv5gn/1) in build/india_bus.zip. CC BY 4.0. SHA-256 785205d70db002c48bd511d2b2ae20441727faa7718350824f4479e8e0f835f8. Only exact ACC.txt files are read. Duplicate checksums, discontinuities, low sample counts and implausible magnitudes are filtered. Whole-second timestamps are approximately resampled to 10 Hz, with at most 24 non-overlapping eight-second windows per file. The model adds 1,078 weakly labelled Kolkata windows to training. No test-city windows enter training.

| Evaluation | Baseline | With Kolkata |
|---|---:|---:|
| Bhubaneswar, 163 windows scored motorized | 48.5% | 100% |
| Durgapur, 71 windows scored motorized | 14.1% | 84.5% |
| QROWD validation grouped accuracy | 80.3% | 79.9% |
| QROWD validation coverage | 72.3% | 70.1% |

A model calling everything motorized would score 100% on both bus sets. The data may include boarding, waiting or walking, and individual riders may overlap across cities. This is a distribution check only. The prior forest assigned car probability of at least 0.8 to 44 Bhubaneswar windows. The app now requires additional evidence to refine a forest motorized prediction. TFLite, user selections and personalized labels can still supply a specific mode. No crash model was trained from ordinary bus motion.

## India priorities and comparison

[Life360](https://support.life360.com/hc/en-us/articles/23053716563223-Life360-and-Battery-Usage) describes high-precision GPS while travelling and roughly 10% shorter battery life over a day with substantial variation. This is a vendor estimate. WithFam needs a physical comparison before making a savings claim. Following the academic plan, alternate versions on the same phones and commute. Record screen-off consumption per hour, GPS time, sensor time, mobile bytes, false departures per stationary hour, mode confusion by trip, median and 95th percentile detection delay, and missed arrivals. Include charging and unplugging at 14%, denied notifications, SOS, stopping sharing during reserve and restarting offline.

1. Test an optional two-wheeler trip check-in. A rider can pick a destination and a grace period before moving. If overdue, show the last confirmed update and a call action. Never interpret a pothole or a missing GPS fix alone as a crash. Prioritize separate scooter and motorcycle labels given the [Indian road safety report](https://static.pib.gov.in/WriteReadData/specificdocs/documents/2025/jul/doc2025712584501.pdf).
2. For mixed bus, metro, auto and walking journeys, offer a one-tap correction after arrival in the user's preferred language. Keep corrections local by default. Enrol volunteers separately and split evaluation by person, handset, route and city. Include phone in pocket, handlebar mount and passenger seats. Measure false car labels on autos and scooters.
3. For patchy mobile data, offer a low-data journey mode inspired by [Traccar Client](https://github.com/traccar/traccar-client) update controls and [OwnTracks monitoring modes](https://github.com/owntracks/booklet/blob/master/docs/features/android.md). Prioritize one fresh authorized fix on reconnect, suppress expired ETAs and never replay an old departure as live. Keep SOS independent of data-saving preferences.
4. Evaluate [IIIT Sri City SIDDI](https://iiits.ac.in/research/research-groups/edge-intelligence-and-distributed-systems-eids-lab/) only after checking its sensor format, labels and reuse terms. Road traffic observations are not automatically phone motion training data.
