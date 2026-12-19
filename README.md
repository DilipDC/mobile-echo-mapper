# Mobile Echo Mapper

An experimental Android acoustic echo-mapping prototype written in Kotlin.

The app plays a short frequency-swept chirp through the phone speaker, records the microphone response, searches for a delayed matching signal, and plots approximate echo distances by phone direction.

## Version 0.3 improvements

- Redesigned dark mobile interface with scan status, measurement details, and troubleshooting guidance.
- 16-sector compass-direction coverage grid with attempted sectors and accepted echo points.
- Rotation-vector compass, with accelerometer + magnetometer fallback.
- Phone posture check using the screen normal and top-edge orientation.
- Hold upright in portrait position, screen facing outward, top edge pointing up.
- Clockwise rotation guidance and live heading display.
- Echo processing estimates direct chirp arrival first, then searches for a later reflected chirp. This compensates for much of the speaker/microphone and playback-start delay.
- Chirp band moved to 3.2–9.2 kHz for better compatibility with typical phone audio hardware.
- Selects a supported mono sample rate instead of assuming one fixed rate.
- Prefers the Android unprocessed microphone input when supported, then falls back to the regular microphone.
- Shows microphone signal level, direct chirp match, reflection match, and a reason when no echo is accepted.
- CSV export includes measurement angle and microphone level.

## How to hold and scan

1. Hold the phone upright in portrait position.
2. Keep the top edge pointing upward and the screen facing the area you want to measure.
3. Hold at chest height. Do not cover the phone speaker or microphone.
4. Start scanning and turn your body slowly clockwise through one full circle.
5. The 16 sectors fill as measurements are attempted. Orange dots represent accepted echo estimates.

The rotation sensors measure phone orientation. They do **not** determine the user's walking position or create a motion-capture track. The grid shows compass directions around one scan location.

## Important limits

This is an experiment, not LiDAR or a material-identification device. It does not identify whether a surface is wood, metal, glass, concrete, or another material. It only attempts to detect acoustic reflections and estimate approximate range.

Phone speakers and microphones are not calibrated sonar hardware. Their response, speaker/microphone placement, acoustic echo cancellation, room reverberation, device processing, cases, ambient noise, and surface angle all affect results. Some phones may not produce usable echoes. Do not use this app for navigation, collision avoidance, or safety-critical measurements, and do not treat its points as a dimensionally accurate 3D model.

## Build on Linux

Requirements:
- JDK 17 or newer (JDK 21 is fine).
- Gradle 8.9.
- Android SDK Platform 35 and Build-Tools 35.0.0.

Install Android command-line tools only if you do not want Android Studio. Set the actual SDK path:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle assembleDebug
```

APK output:

```
app/build/outputs/apk/debug/app-debug.apk
```

Install on a connected Android phone with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

MIT. See [LICENSE](LICENSE).
