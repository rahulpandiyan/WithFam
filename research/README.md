# WithFam Research Track (PRD FR-38 & FR-39 — P2 Only)

This folder documents offline evaluation. The Android pilot includes the motion hint below and the experimental [Ride Check](RIDE.md). The motorcycle fall classifier stays offline.
Per PRD §4 and §10.6:
- **Do NOT bundle unvalidated third-party `.tflite` weights** into production builds.
- **No automatic crash/fall alerts or emergency dispatch** until independent validation, device/placement testing, and safety review pass.
- **No always-on raw IMU collection** in MVP; normal rides only with explicit consent.

## What belongs here vs. in the app

| Problem | MVP (in `android/`) | Research (offline ML here) |
|---|---|---|
| Low battery / power saver | `BatteryHealth.kt` (Android `BatteryManager`, no ML) | Not an ML problem |
| Stationary vs. moving | `MotionClassifier.kt` + optional Play Services `ActivityRecognition` | Fine-grained transport mode (auto/bike/metro/car) |
| Arrival / departure | `ArrivalEngine.kt` (PRD §10.3 hysteresis + dwell) | Tune radii/dwell on labeled routes |
| Crash / fall candidate | `CrashCandidateDetector.kt` (OFF by default, rule baseline) | Compare logistic regression / random forest / CNN-LSTM offline |

## Public datasets to evaluate offline

- **SisFall** (University of Antioquia): accelerometer + gyroscope falls vs. daily activities (verify license & age/placement limits).
- **UCI HAR**: smartphone accelerometer/gyroscope stationary, walking, stairs.
- **Powered two-wheeler fall/critical events (2019)**: PRD ref E13 (motorcycle-mounted IMU — *not* phone-in-pocket ground truth).
- **Collecty (2023)**: PRD ref E14 multimodal smartphone transport modes.
- **IIIT Sri City / SIDDI**: PRD ref 35 Indian road dataset leads.

## Reference open-source TFLite / LiteRT pipelines

- Fall CNN → TFLite: https://github.com/sherry430/Fall-detection-tflite
- SisFall LSTM/CNN-LSTM → TFLite: https://github.com/1saifj/Fall-Detection-System-SisFall-Dataset-Raspberry-Pi
- SisFall preprocessing: https://github.com/suyash16999/Fall-Detection-System
- Quantized Android HAR (`fp16`/`int8`): https://github.com/sumeyye-agac/har-to-tflite
- Android LSTM HAR tutorial: https://github.com/curiousily/TensorFlow-on-Android-for-Human-Activity-Recognition-with-LSTMs

## Required evaluation protocol before enabling any model

1. Split train/val/test by **rider, device, route, and trip** (never overlapping windows).
2. Report **precision, recall, PR-AUC, missed cases, confidence intervals, and false alarms per 1,000 trip hours** across phone placements (pocket, handlebar, bag).
3. Plug any approved LiteRT model into `IncidentModelAdapter` (`CrashCandidateDetector.kt`) or `ActivityClassifierAdapter` (`MotionClassifier.kt`) behind a feature flag.

## Pilot motion hint

Source: Anguita et al., [UCI Human Activity Recognition Using Smartphones](https://doi.org/10.24432/C54S4K), CC BY 4.0. Download the [archive](https://archive.ics.uci.edu/static/public/240/human+activity+recognition+using+smartphones.zip) to build/uci-har.zip and run `python research/train_motion.py` with NumPy. The coefficients in MotionProbe.kt are rounded to six decimal places.

Logistic regression uses the log standard deviation and log mean absolute successive difference of total acceleration magnitude in g, subsampled to 12.5 Hz. The positive group is walking and stairs. The negative group is sitting, standing and lying down. With the fixed 0.95 score threshold the official held-out participant split yielded 1,387 true positive and 1,560 true negative windows, zero errors. These overlapping windows are not independent. It is a narrow waist-mounted dataset without driving, phone handling or loose pocket negatives. Results do not validate energy use or real-world location accuracy.

With motion access, the app uses a significant-motion sensor where available, Google activity transitions, and short accelerometer windows. The model can prompt location acquisition only. GPS validity, grant checks and dwell still govern writes. No raw readings are persisted or uploaded. The emulator route exercises GPS timing without establishing motion sensor accuracy.
