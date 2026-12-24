#!/usr/bin/env bash
# The release-APK check (#446): install the play release build, R8 shrinking and all, on a running emulator, open it, and check that monitoring and the status
# notification come up and nothing crashed. Phone testing uses debug builds, so this is where a shrinking problem at start-up shows.
#
# Run from the repo root after ./gradlew assemblePlayRelease, with ANDROID_SERIAL naming the emulator (adb devices). It refuses anything else: it uninstalls the
# app first, and a phone's copy would lose its settings and history.
set -euo pipefail

package=com.almothafar.simplebatterynotifier
unsigned=app/build/outputs/apk/play/release/app-play-release-unsigned.apk

case "${ANDROID_SERIAL:-}" in
	emulator-*) ;;
	*)
		echo "Set ANDROID_SERIAL to the emulator's serial (adb devices), never a phone's: it uninstalls the app first." >&2
		exit 2
		;;
esac

build_tools="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -n 1)"
apksigner="$build_tools/apksigner"
[ -f "$apksigner" ] || apksigner="$build_tools/apksigner.bat" # Windows
adb="$ANDROID_HOME/platform-tools/adb"
work=$(mktemp -d)

# Signed with a key made for this run alone: the app is uninstalled before the install, so no key has to match, and the Play upload key stays out of it.
keytool -genkeypair -keystore "$work/check.p12" -storepass release-check -alias check -keyalg RSA -keysize 2048 -validity 1 -dname "CN=release check"
"$build_tools/zipalign" -f -p 4 "$unsigned" "$work/aligned.apk"
"$apksigner" sign --ks "$work/check.p12" --ks-pass pass:release-check --ks-key-alias check --out "$work/release.apk" "$work/aligned.apk"

"$adb" logcat -b crash -c
# A fresh install, as a new user gets: an update would start monitoring through the restart-after-update receiver (#349), not through opening the app.
if "$adb" shell pm path "$package" > /dev/null; then
	"$adb" uninstall "$package" > /dev/null
fi
# Uninstalled again on the way out, pass or fail: Gradle can't install its debug build over one signed with this run's key, so the next test run would fail.
trap '"$adb" uninstall "$package" > /dev/null 2>&1 || true' EXIT
"$adb" install "$work/release.apk"
"$adb" shell pm grant "$package" android.permission.POST_NOTIFICATIONS
"$adb" shell am start -W -n "$package/.ui.MainActivity" > /dev/null

monitoring_up() {
	"$adb" shell dumpsys activity services "$package" | grep -q PowerConnectionService \
		&& "$adb" shell dumpsys notification | grep "pkg=$package " | grep -q "channel=battery_status"
}

for _ in $(seq 30); do
	monitoring_up && break
	sleep 1
done
# A few seconds of running before the crash log is read, so a crash just after start-up shows, not only one before monitoring came up.
sleep 5

if "$adb" logcat -b crash -d | grep -q "Process: $package"; then
	"$adb" logcat -b crash -d
	echo "The release APK crashed." >&2
	exit 1
fi
if ! monitoring_up; then
	echo "The release APK started, but monitoring or its status notification did not come up within 30 s." >&2
	exit 1
fi
echo "Release APK: monitoring and the status notification are up, and nothing crashed."
