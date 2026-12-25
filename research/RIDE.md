# Ride Check 0.4.0 pilot

## Use and scope

In Safety choose Set up a ride during active sharing. The session lasts up to two hours and stops if the sharing service ends. Location-sharing consent is independent. Trip checks default to local only. A user can explicitly select a single automatic request for all current circle members, including members who cannot see their location. This option is separate from manual SOS practice. The 15-second practice countdown never sends. Test with the practice button or replay tests only. Never stage a fall or risky drive.

The candidate rule requires two measured speeds at least 5.56 m/s, GPS accuracy at most 25 metres, a recent acceleration peak at least 30 m/s² with rotation at least 4 rad/s, two seconds of relative stillness, and two stopped readings at most 1.5 m/s separated by at least five seconds. Timing, sample quality and gap checks live in RideEvidence.kt. Sensor sampling targets 50 Hz only during the opted-in session. There is no guarantee of sampling cadence or timely notification. The phone can move independently of its user. Soft collisions, cyclist incidents, movement after impact, damage to the phone, sparse readings and power saving can all cause misses. A phone drop around a stop can cause a false alert.

The cancel window begins only after the evidence check. A high-importance local notification and Safety controls permit cancellation. After 60 seconds, a late timer, missing notification, lost access, or a changed circle can prevent escalation. The app submits RIDE_CHECK once, then reverts to local-only. It can send RIDE_REPLY manually during that session. The app sends neither raw sensor data nor route coordinates in these events. Ordinary location sharing continues under separate grants. An event stored in Firestore is not proof of delivery. Automatic messages are unanswered checks, never a confirmed crash, automatic call or emergency dispatch. An offline phone, paused cloud host or blocked notifications may prevent delivery. No phone crash validation, alarm reliability or battery claim is made.

The optional encrypted summary replaces the previous saved summary on normal session end and can be deleted in Safety. It contains only a user-selected mode if present, duration, peak measured speed, count of reliable readings and longest gap including the start and end. A gap is not evidence of a stop. Ending the process abruptly can lose the summary. Sign-out clears storage.

## Reproduction

From the workspace root with Python 3, NumPy, SciPy and PyArrow installed, run `python research/train_ride.py`. The script downloads public archives into build/ and prints their SHA-256 hashes. Remove the derived build/trips.npz cache before changing dataset versions. No family location history is used.

### Travel classification

[QROWD Transport Mode Detector](https://github.com/QROWD/QROWD_TMD), cleaned.csv.bz2, Apache 2.0 (see QROWD-LICENSE.txt). Acceleration is converted to magnitude, sorted, split across participant, label and timing boundaries and interpolated at 10 Hz. The e-bike and bicycle labels are combined. The model uses 80-sample windows, log variation, differences, crest and absolute magnitude ratios, and ten lag correlations with regularized class-balanced multinomial logistic regression. The Android implementation samples near 10 Hz from the live stream, which can differ from offline interpolation.

Seven of 32 participant IDs were held out using index modulo five. The five-way model got 1,820 of 3,115 windows right. The app groups car, bus and train and abstains below a combined 0.80 score. That exploratory grouping was chosen after reviewing errors, so the following results are descriptive and need a new independent test. It retained 1,815 windows, 1,749 correct. Rows are actual labels, columns predicted, excluding abstentions.

| Mode | Walking | Cycling | Motorized | Abstained |
| --- | ---: | ---: | ---: | ---: |
| Walking | 482 | 9 | 4 | 278 |
| Cycling | 27 | 12 | 3 | 57 |
| Motorized | 6 | 17 | 1255 | 965 |

Cycling is weak. There is no automatic motorcycle, auto-rickshaw, road-versus-rail, driver identity or injury inference. Mode is local, manually correctable and never used for dispatch.

### Motorcycle falls, offline only

Boubezoul, Dufour, Bouaziz, Larnaudie and Espié, [Dataset on powered two wheelers fall and critical events detection](https://doi.org/10.1016/j.dib.2019.103828), 2019, CC BY 4.0. Converted the two supplementary archives mmc2 and mmc3 from millisecond motorcycle recordings to 50 Hz. The experimental logistic regression uses logged maxima of acceleration magnitude, gyro magnitude, one-second mean rotation and changes in acceleration magnitude. The weights in fall-research-weights.csv apply to whole recordings, not live frames.

Leave-one-recording-out results were 4 true positives, 6 true negatives, 1 false positive and 0 false negatives. These are staged motorcycle maneuvers with mounted instrumentation. They do not establish smartphone or passenger-car crash performance. Do not use this model for emergency dispatch. Before release collect independent consented validation covering devices, riders, placements, road conditions and ordinary negative events, and report missed incidents and false alerts per trip hour.
