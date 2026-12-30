# Crosstour Test

A small, rough Android home screen for a car head unit with Android 8.1 (1920x720, 160 dpi). It is a test, not a finished
launcher. It answers four questions about a unit: does our home screen survive a restart, how smoothly does our own map
draw, can a panel sit on top of Google Maps or ZLink, and can a normal app reach the maker's Bluetooth service.

Plain Java, no libraries. The map shows invented streets.

## Build

Needs a JDK (11 or newer), Python 3, bash (Git Bash on Windows) and an Android SDK with `build-tools;35.0.0` and
`platforms;android-36`.

    keytool -genkeypair -keystore my-key.jks -alias k -keyalg RSA -validity 9000     # once
    export ANDROID_SDK_ROOT=/path/to/sdk LAUNCHER_KEY=/path/to/my-key.jks LAUNCHER_KEY_PASS=your-password
    ./build.sh

The result is `out/launcher.apk`, plus `out/launcher.json` for the update check. If your key has another alias, set
`LAUNCHER_KEY_ALIAS`. An update only installs over a version signed with the same key.

To release a new version, raise `versionCode` and `versionName` in `AndroidManifest.xml`. For your own copy, change the
addresses in `src/crosstour/launcher/Addresses.java` and `res/xml/network.xml`.

## Flip screen

For a unit that is mounted upside down. "Flip everything" uses Android's own rotation setting and needs "Modify system
settings". "Backup way" keeps one invisible dot on top of every app that asks for the turned direction, and needs "Display
over other apps". "Only this app" needs nothing. A flip goes back after 20 seconds unless you tap "Keep it", and a kept
flip is set again after a restart. Tap "Back to normal" before you uninstall, or the rotation setting stays as it is.

## Remote testing

"Remote testing" lets a PC run the tests while you are parked. The unit shows a code. On the PC, with Node 22 or newer:

    export CROSSTOUR_REMOTE_DIR=/a/private/folder      # keeps the code, so not inside git
    node pc/remote.mjs link THE-CODE
    node pc/remote.mjs wait
    node pc/remote.mjs run help
    node pc/remote.mjs run "scan 20" "bt devices" "screen 50"

Only a person at the unit can switch it on, it stops after an hour, and there is no way to send code. Anyone who has the
code can use it while it is on, so treat it like a password; "Make a new code" replaces it. Messages are encrypted with
AES-256-GCM, with a key made from the code, and go through ntfy.sh, which sees only their size and time and the network
addresses of both sides. ntfy.sh keeps them for up to 12 hours.

`Bt.java` decides what can go to Bluetooth and the car, whoever asks: live data requests (OBD service 01) and a short list of
adapter words. No trouble codes, no clearing, no writing, no calls, no contacts.

## Car data

Shows live values that a separate phone app, Crosstour Link (not published here), reads from the car: engine speed, speed and coolant temperature on the
home screen, battery voltage and fuel level on the "Car data" page. Put the unit on the phone's hotspot, start Crosstour
Link on the phone, switch on "Car data", and tap Allow on the phone when both show the same number. That is needed once.

The phone sends and the unit shows. The phone ignores everything after the unit's greeting, so nothing on the network can make it ask
the car for anything. The connection isn't encrypted beyond the hotspot's own Wi-Fi encryption.

## What it sends

Nothing until you tap a button. "Check for update" asks the addresses in `Addresses.java`, in order, and checks the file
before Android asks whether to install it. "Send report" saves the results on the unit, then sends them as text to the
second address. "Car data" stays off until you switch it on. Then the unit connects only to the phone that gives it Wi-Fi, never to the
internet, and sends one line: a random number it made itself, so the phone can recognise it. The unit's own OBD test now
exists only as the remote command `obd`: it asks a Vgate adapter for its name and the car for its engine speed. The report has no serial numbers, network or Bluetooth addresses, network names or coordinates.
