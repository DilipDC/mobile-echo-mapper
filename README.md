# Mobile Echo Mapper

An experimental Android acoustic echo-mapping prototype written in Kotlin.

The app plays a short frequency-swept chirp through the phone speaker, records the microphone response, searches for a delayed matching signal, and plots estimated echo distances by phone heading.

## Current prototype

- Native Android activity and custom radar view; no third-party runtime libraries.
- Microphone permission handling.
- Short speaker chirp and microphone capture.
- Normalized matched-filter echo detection.
- Rotation-vector heading capture when the device provides that sensor.
- 360-degree sweep workflow: rotate the phone slowly while scanning.
- CSV export of detected points.
- GitHub Actions workflow to build and upload a debug APK.

## Important limitations

This is an experiment, not a LiDAR replacement. Phone speakers and microphones are not calibrated sonar hardware. Their frequency response, acoustic echo cancellation, case design, room reverberation, noise, and speaker-to-microphone coupling can strongly affect results. Some phones may not reproduce the chirp frequencies reliably.

A single phone does not recover a complete 3D model. The radar view is a 2D top-down plot of distance estimates associated with measured headings. Treat every result as approximate and device-dependent. Do not use it for navigation, collision avoidance, or safety-critical measurements.

## Build on Linux

Requirements:
- JDK 17 or newer (JDK 21 is fine).
- Gradle 8.9.
- Android SDK Platform 35 and Build-Tools 35.0.0.

Set the SDK path (adjust if yours is different):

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

Install over USB with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Use

1. Install and open the app.
2. Grant microphone permission.
3. Hold the phone steadily, with its microphone and speaker unobstructed.
4. Press **Start 360° scan** and rotate slowly in place.
5. Press **Stop** when finished.
6. Export the scan as CSV if needed.

Use a quiet room and a large, hard, flat surface for initial experiments. Avoid testing close to ears or at uncomfortable volume. The app intentionally uses a moderate playback level.

## License

MIT. See [LICENSE](LICENSE).
