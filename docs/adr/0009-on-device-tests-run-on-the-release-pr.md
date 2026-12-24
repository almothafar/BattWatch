# On-device tests run on the release PR, not on every PR

The on-device tests in `app/src/androidTest` (#446) use Google's tools: Espresso for the app's screens and UI Automator for the notification shade. CI also installs the `play` release APK on the same emulator and checks that monitoring and the status notification start (`tools/e2e/release-check.sh`), since phone testing uses debug builds and R8 problems would otherwise ship unseen. The `foss` release differs in one class (ADR 0011) and is built but never started. Both run in their own workflow, `e2e.yml`, on the release-please PR and by hand. The job takes 4 to 5½ minutes (measured on #458) beside the normal check's 3, and normal PRs keep the shorter wait, so a break is caught before a release is cut rather than before the PR that caused it merges. They run on an emulator only, never on a phone: Gradle's test run installs a debug build over the app and uninstalls it at the end, which wipes its settings and history.

## Considered Options

- **Longer Robolectric tests**: turned down in #446. No real Android, notification shade or release build, and the picker's Robolectric tests already check that the collapsed line follows the choice.
- **Maestro**: turned down in #446. It drives the installed release APK from outside, but it can't set the app's saved settings, and it is one more tool, not Google's. The release check covers a release build's start-up instead.
- **On every PR**: turned down in #446 for the wait an emulator adds to each one. Running on every master push instead takes two changes to `e2e.yml`: a `push` trigger, and the job's `if:` letting it through.
- **Gradle Managed Devices**: turned down in #446. Gradle starts and stops an emulator of its own, so the release check, which needs adb, would have to boot a second one.
