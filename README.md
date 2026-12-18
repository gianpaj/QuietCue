# QuietCue

Silently mouth **“Open app”** or **“Send”**. QuietCue uses motion from Pixel Buds Pro 2 to guess which command you mouthed. You train it on your own movements. Everything runs on your Android phone, without microphone or internet access.

[Set up QuietCue on Android](ANDROID.md) · [Build the app](#build-and-run) · [See the results](#what-worked)

<p align="center">
  <img src="screenshots/live.png" width="31%" alt="Live 8–16 Hz angular velocity trace from Pixel Buds Pro 2 with an Open app prediction">
  <img src="screenshots/compare.png" width="31%" alt="Repeated Open app recordings in mint and Send in blue, with 11 of 12 forced choices correct">
  <img src="screenshots/score.png" width="31%" alt="Confusion matrix showing 27 of 30 correct decisions including movement controls">
</p>

These screenshots show real Pixel 10 recordings. The Live frequency counts Android sensor events. Bluetooth delivery can be uneven, so the display cannot tell us how often the earbuds take independent measurements.

## Try it

1. **Live** — Wear both Buds and start a session. Turn your head gently and check that the trace responds.
2. **Train** — Choose Quick. Follow three minutes of randomized prompts. For “Open app”, silently form the words. For Jaw only, open and close your mouth without forming words.
3. **Commands** — Start in Manual mode. Wait for the countdown to finish, then mouth a command once. QuietCue can reject an unfamiliar movement. The score measures similarity to your examples.
4. **Results** — Record a separate Test session in Train, then compare predictions with the prompts in Results.

Simulation is the default. Hands-free mode only shows predictions. QuietCue never sends a message automatically. It cannot dictate sentences or type into other apps.

## What worked

One wearer trained on 30 trials and completed 30 fresh randomized trials without reinserting the earbuds. The test included six trials per command and six each of rest, jaw opening and small head movements. Both scores below use the same test session with known cue timing.

| Test | Result | Baseline |
| --- | --- | --- |
| Choose between the two commands | **11/12** correct (92%, 95% Wilson interval 65–99%) | 50% by chance |
| Allow unknown and include controls | **27/30** correct (90%, 87% balanced accuracy) | 60% if always unknown |

QuietCue identified 10 of 12 commands with rejection enabled. It rejected 17 of 18 controls and predicted “Send” once during rest. Duration and intensity alone may help distinguish the two commands. We still need tests with other wearers and earbud fits.

**Hands-free detection is harder.** When we replayed the same recording without cue timing, the detector matched 8 of 12 commands and accepted three movements outside command cues. We used that recording to adjust the detector, so this is an exploratory result.

## Build and run

Use JDK 21, the Android SDK platform 36.1 and Platform Tools. Set `ANDROID_HOME` to your SDK directory and put `adb` on your path. The included Gradle wrapper downloads build dependencies on first use.

```sh
git clone https://github.com/gianpaj/QuietCue.git
cd QuietCue
./gradlew assembleDebug testDebugUnitTest
```

For a first install over USB, connect your authorized Android device. The uppercase `-R` refuses to replace an existing installation.

```sh
adb -d install -R build/outputs/apk/debug/QuietCue-debug.apk
```

Android 14 is the minimum install version. We tested **Pixel 10, Android 17 and Pixel Buds Pro 2**. This build checks for that exact earbud sensor. It never falls back to the phone's motion sensors.

**Read the [Android setup and access risks](ANDROID.md) before connecting.** Android restricts head tracking on the tested Pixel. QuietCue uses Shizuku to briefly allow registration system-wide. Other apps can register during that window and keep receiving data afterward. Once Shizuku is running, you can start a session without a computer. Restart Shizuku after rebooting.

## How it works

[Sensor acquisition](src/main/java/dev/gianpaj/quietcue/Buds.kt) reads rotation and angular velocity from Android's type 37 head tracker. [Signal processing](src/main/java/dev/gianpaj/quietcue/Signal.kt) uses sensor timestamps to put unevenly spaced samples on a 100 Hz grid. The live filter tracks 8–16 Hz motion. [Recognition](src/main/java/dev/gianpaj/quietcue/Recognition.kt) uses dynamic time warping to compare motion patterns across three axes with your training examples.

Recordings stay in app storage unless you export them. This repository includes the app and standalone tests. The original sensor recordings remain private.
