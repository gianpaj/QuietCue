# Use QuietCue on Android

QuietCue can start a new measurement session on the phone without a computer. We tested one Pixel 10 running Android 17 with Pixel Buds Pro 2. A USB-disconnected run produced 443 events in 3.83 seconds. We have yet to verify a long session away from Wi-Fi.

**Before you grant access:** Shizuku can give apps powerful Android shell privileges. Only authorize a QuietCue build you trust. While QuietCue connects, **all apps** can briefly register for head tracking. Restoring the restriction blocks new registrations. Existing listeners can keep receiving measurements. Skip this experiment if that risk is unacceptable.

## 1. Install and pair

1. [Build and install QuietCue](README.md#build-and-run) or install an APK built from trusted source. Once installed, the app needs no computer to start a session. The minimum install version is Android 14. Other phones may lack compatible head tracking.
2. Connect both Pixel Buds Pro 2, put them in and select them for media output. In the Buds settings, enable **Spatial Audio** and **Head Tracking**. QuietCue looks for the exact sensor name `Pixel Buds Pro 2` and type 37. It never substitutes the phone's motion sensors.
3. Install [Shizuku from its official release](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0). We tested version 13.6.0. Use the wireless debugging method on a trusted Wi-Fi network. QuietCue refuses the root backend.
4. Open [Developer options](https://developer.android.com/studio/debug/dev-options) on the phone. On a Pixel, tap **Settings → About phone → Build number** seven times to reveal the menu if necessary. Follow [Shizuku's setup guide](https://shizuku.rikka.app/guide/setup/) to enable debugging for pairing.
5. In Shizuku, choose **Pairing** and allow notifications. Open **Settings → System → Developer options → Wireless debugging**. Tap **Pair device with pairing code** and enter the code only in Shizuku's notification.
6. Return to Shizuku and tap **Start** under wireless debugging. Wait for the running status. Turn Wireless debugging back off and check that Shizuku is still running. Restore any other debugging settings you changed. After a reboot, start Shizuku again on trusted Wi-Fi.

## 2. Check the motion stream

Open QuietCue on the phone. Keep it in the foreground.

1. Choose **Live → Start session**. Seeing **Sensor access restricted** before you start is expected on the tested Pixel.
2. Tap **Connect** when QuietCue asks. Approve QuietCue in Shizuku if prompted.
3. Wait for **Receiving measurements**, a nonzero frequency and a moving trace. Gently turn your head to check the response. A registration message alone does not establish that the Buds are sending data.
4. **Head-tracker restriction restored** is expected. The existing listener continues receiving events. Tap **Stop session** when finished.

To check operation away from home, unplug USB and turn Wi-Fi off while keeping Bluetooth on. Start a **new** session. Verify at least 30 seconds of changing measurements, then stop. A session started before disconnecting only tests whether an existing connection survives.

## 3. Train and try the commands

Choose **Train → Quick → Training → Start experiment**. The session takes about three minutes. Keep still during the countdown. Silently mouth quoted words once. For **Jaw only**, open and close your mouth without forming words. Follow the remaining movement and rest cues.

In **Results**, select the training session to see how many examples qualified. Each mode needs at least two usable examples for each of two commands. If hands-free examples are missing, try another training session with less head movement.

Start with **Commands → Manual → Start countdown**. Mouth either command once when the cue appears. The app shows a similarity score and can reject a movement as unknown. Leave **Allow manual actions** off to stay in simulation. Hands-free mode never launches apps or sends messages. It can mistake ordinary movement for a command.

To record whole sentences, see [Record silent sentences](DICTATION.md). Dictation opens the access window again for **each recording**, not once per session.

## Troubleshooting

| What you see | What to check |
| --- | --- |
| Shizuku pairing stalls | Check trusted Wi-Fi, Wireless debugging and Shizuku notification permission. Use a fresh code on the phone. |
| Start Shizuku or authorization failed | Check Shizuku is running and lists QuietCue in authorized apps. Reopen QuietCue. |
| Pixel Buds disconnected or head tracker unavailable | Confirm both Buds are connected to this phone for media output. Check Spatial Audio and Head Tracking. |
| Listener registered, waiting or stalled | Check the Buds are worn, the correct output is active and QuietCue is in the foreground. Stop and start a fresh session. |
| SensorService refused access | The Android build may not support the test switch. Do not disable platform protections. |
| Restoration could not be verified | Stop the session and wait for the ten-second fallback. If uncertain, reboot the phone or run `adb -d shell cmd sensorservice restrict-ht` from an authorized computer. |

To remove access, stop QuietCue and revoke its authorization in Shizuku. If you no longer need Shizuku, stop it and forget its pairing under Wireless debugging. Export recordings to local storage before uninstalling QuietCue.

## How the connection works

On the tested Pixel, [Android SensorService](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/services/sensorservice/SensorService.cpp#910) restricts head trackers and protects its test switch with the signature permission `MANAGE_SENSORS`. The app cannot request that permission through an ordinary Android dialog.

[PhoneAccess.kt](src/main/java/dev/gianpaj/quietcue/PhoneAccess.kt) requests Shizuku authorization. [TrackerWindow.kt](src/main/java/dev/gianpaj/quietcue/TrackerWindow.kt) accepts only fixed open and restore operations. It runs `cmd sensorservice unrestrict-ht` under the shell account. [Buds.kt](src/main/java/dev/gianpaj/quietcue/Buds.kt) queries a fresh sensor manager to avoid cached empty lists. Silent 48 kHz 5.1 PCM playback activates Android's spatializer without opening an audio input.

QuietCue requests `restrict-ht` after the first sample, after a 4.5-second wait without samples, or when the app leaves the foreground. A separate shell timer requests restoration after ten seconds if the caller stops responding. These safeguards cannot guarantee restoration if Android kills every process involved.

A successful command session connection writes `access.csv` in the session folder. Compare its restoration timestamp with `sensor_ns` in `events.csv`. The first checkpoint follows listener setup, so the interval between checkpoints understates the full time the switch was open. Dictation writes no `access.csv`. It saves the restoration time as `restored_ns` in `take.json`.
