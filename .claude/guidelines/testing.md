# BattWatch — testing

> Detail companion to [`../guidelines.md`](../guidelines.md). Read this before adding or changing tests.

## Testing Strategy

The project uses **JUnit 4** for pure logic, with **Robolectric** and **Mockito** available for framework-dependent tests. `build.gradle` sets `testOptions.unitTests.includeAndroidResources = true` so Robolectric can resolve app resources.

### Unit Tests (JUnit) — prefer these
- Extract pure, Android-free helpers and test them directly (e.g. `SystemService.estimateFullCapacityMah`, `NotificationService.isWithinTimeRange`, `TemperatureUtils`, `BatteryDO.getBatteryPercentage`).
- Cover edge cases: division by zero, boundaries, unsupported/`MIN_VALUE` readings.

### Framework Tests (Robolectric + Mockito)
- Use `@RunWith(RobolectricTestRunner.class) @Config(sdk = 34)` — targetSdk 36 is beyond Robolectric's supported range.
- SharedPreferences-backed state (cycle tracker, design capacity) via a real `ApplicationProvider` context.
- Receivers: drive `onReceive` with a sticky `ACTION_BATTERY_CHANGED` intent and `mockStatic(NotificationService.class)` to assert which alert is chosen; reset static de-dup state between tests.

### Add tests with new logic
- New business logic (thresholds, state machines, parsing) should ship with tests that would fail on regression.

### Two builds, `play` and `foss`
- They differ in one class, `ui/ReviewCard` ([ADR 0011](../../docs/adr/0011-the-review-card-is-in-the-play-build-only.md)). Tests go in `src/test`, which both share; `src/testPlay` and `src/testFoss` hold only what is about that difference. CI runs the whole suite on the play build, and on the foss build only the test that no closed-source Google library got in.
- Day to day, run the play build's: `./gradlew testPlayDebugUnitTest` and `./gradlew :app:lintPlayDebug`. A plain `./gradlew test` runs the suite four times.

### On-device tests (Espresso + UI Automator)
- `app/src/androidTest` holds end-to-end tests of the main happy paths (#446): Espresso taps through the app's screens, UI Automator reads the notification shade, and `dumpsys battery` fakes the battery (`Emulator` in the same folder). Keep them few: a path earns one when it is one of the four main happy paths listed in #446, or when it crosses screens, the shade or the system, which Robolectric can't reach.
- **Emulator only, never a phone.** Gradle's test run installs a debug build over the app and uninstalls it at the end, which wipes its settings and history. With phones connected, name the emulator: `ANDROID_SERIAL=emulator-5554 ./gradlew connectedPlayDebugAndroidTest`.
- The release-APK check installs the release build (R8 included) and checks that monitoring and the status notification start: `ANDROID_SERIAL=emulator-5554 bash tools/e2e/release-check.sh` after `./gradlew assemblePlayRelease`. It refuses a serial that isn't an emulator's, and uninstalls the app when it finishes.
- CI runs both in `e2e.yml` on the release-please PR and by hand, not on every PR ([ADR 0009](../../docs/adr/0009-on-device-tests-run-on-the-release-pr.md)).

