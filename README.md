# Sillage

Android app for sailing navigation, with a live instruments screen showing
speed, heading, GPS position, maximum speed, and distance for the current run, an
OpenSeaMap screen, and a seven-day daily forecast powered by Open-Meteo.

[Documentation en français](https://skall34.github.io/Sillage/)

## Man overboard

The red **MoB** tab records a recent GPS position and points toward it relative
to the top of a level phone. It shows the distance and available GPS accuracy.
The position is saved locally, excluded from Android backup, and retained until
the user confirms **New MoB**. If no recent GPS fix is available, the first
subsequent fix is recorded and marked as delayed; it may not represent the
incident position. An existing position remains active while a new fix is
pending. The MoB screen and a pending capture remain active across screen
rotation. Precise location permission is required.

The arrow is unavailable when GPS or compass readings are stale, or when
position uncertainty makes the direction unreliable. Magnetic declination is
applied to the compass; interference, GPS error, and drift can still make the
guidance inaccurate. The recorded position does not track the person.
**Call emergency services immediately. This app does not send an alert and is
not certified rescue equipment.**

## Run

Open this project in Android Studio with Android SDK 35 and JDK 17 installed,
then sync the Gradle project. The app requests location access for GPS speed and position;
heading is read from the device's rotation-vector sensor and displayed on a
north-up compass referenced to magnetic north, without declination correction.
The instrument panels stack in portrait and sit side by side in landscape.
GPS coordinates use degrees and decimal minutes and are hidden when the latest
fix is 15 seconds old or older. The app requests heading samples at 5 Hz and GPS
updates every 5 seconds, or every second on the MoB screen. Actual update rates
and battery savings depend on the device and system. Less frequent GPS updates
can miss short speed peaks and affect the measured distance.
Maximum speed is updated only after two consecutive, recent GPS fixes agree
within 5 knots. Each fix must have position accuracy of at most 25 metres and
reported speed accuracy of at most 1 knot; the lower speed is used. Missing or
poor accuracy, stale fixes, or interrupted GPS updates break the pair. The
maximum remains `--` until a suitable pair is available and short peaks may be
missed. Reported accuracy is an estimate, and sustained or sufficiently small
errors can still affect the maximum. Instantaneous speed and distance are not
filtered by this rule.
The map and weather screens require an internet connection. The forecast uses
the device's location and includes daily temperature ranges, precipitation
totals, maximum wind speed, and four six-hour wind directions.

Use **Settings → Dark mode** to switch the app's appearance. The setting is
remembered between launches.
Map source and license details are available under **Settings → Legal information**.
Settings also shows the application version.

## Documentation website

The French documentation website is in [`docs/`](docs/). To publish it with
GitHub Pages, push the files to `main` and select **Settings → Pages → Deploy
from a branch**, with branch `main` and folder `/docs`.

## Map

The map uses OpenFreeMap as its online basemap and overlays OpenSeaMap seamarks.
It shows a recent GPS position in blue and any saved MoB position in red.
The map initially centers on the first recent GPS fix without continuously
following it. The position disappears after 15 seconds without a fresh fix.
Map requests disclose the viewed area to the map providers. Map colors do not
follow the app's dark mode. Charts and marks may be missing or outdated; these
community maps and the MoB marker are not certified navigation or rescue
equipment. The app does not replace mandatory safety equipment.

The forecast grid shows each day over two rows in portrait and one column per
day in landscape. Units appear in the headings, with wind speed in knots. In portrait,
weather symbols have accessible condition descriptions and minimum and maximum
temperatures retain their individual colors. Wind arrows represent the circular
mean of the hourly forecast directions for 00–06, 06–12, 12–18 and 18–24 in
the forecast location's local time; they point toward where the wind is going.
In landscape, the numbers in the wind-direction heading are the starting hours
of these six-hour periods. A period with missing hourly data or an indeterminate
mean appears as `--`.
Its colors are indicative, not a safety assessment. Blue marks temperatures
below 10 °C, maximum wind below 9 km/h (about 4.86 kn), or precipitation up to
5 mm. Green marks 10–25 °C, maximum wind of 9–37 km/h (about 4.86–19.98 kn), or
no precipitation. Red marks values above those ranges. Wind thresholds are
applied before rounding for display. Wind direction and weather descriptions
are not rated.

Run the local unit tests and build a debug APK from PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

## CI

The Android build workflow runs tests and builds an unsigned release APK when a
GitHub release is published. It can also be started from the repository's
**Actions** tab with **Android build → Run workflow**. The APK is uploaded as a
workflow artifact; signing is not configured. For a published release, its tag
is embedded as the Android version name and shown in Settings. Manual workflow
runs and local builds use `development` unless a version is explicitly passed
with `-PappVersion=<version>`. This does not change the Android version code.

The instruments are informational only and are not a substitute for certified
navigation equipment.
