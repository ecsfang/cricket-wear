# cricket-wear

An emulator of the **HP-01 calculator watch** (Hewlett-Packard, 1977) for **Wear OS**.
It reproduces the face (LED display and 28 keys) as closely as possible and implements the calculator
and the watch functions (time, date, alarm, stopwatch, timer) as described in the HP-01 owner's
handbook and in US patent 4,158,285.

Current version: **0.9** (package `com.example.hp01`).

> Not affiliated with or endorsed by Hewlett-Packard. HP-01 is a trademark of its owner.

## Compatibility

- Requires **Wear OS 3 or newer** (API level 30+, `minSdk 30`), with a touch screen.
- Any Wear OS watch should work, round or square, any size: the face is drawn on a canvas and scaled
  to the screen. Examples: Galaxy Watch 4/5/6/7, Pixel Watch, and other Wear OS 3+ watches.
- Developed and tested only on a **silver Samsung Galaxy Watch** (Wear OS). Other watches are untested.
- Not for the older Tizen-based Galaxy Watches (before Galaxy Watch 4), nor for Apple Watch.
- Wear OS 2 (API 28-29) would need a lower `minSdk` in `app/build.gradle.kts`; untested.
- Vibration (key click, alarm) and a speaker (alarm beeps) are optional; the app works without them.

## Requirements for building (Ubuntu 24.04)

1. JDK 17: `sudo apt install openjdk-17-jdk unzip wget`
2. Android SDK command-line tools (or install Android Studio instead):
   ```bash
   mkdir -p ~/Android/Sdk/cmdline-tools && cd ~/Android/Sdk/cmdline-tools
   # Download "Command line tools only" for Linux from https://developer.android.com/studio#command-tools
   unzip commandlinetools-linux-*_latest.zip
   mv cmdline-tools latest
   ```
3. Environment (add to `~/.bashrc`):
   ```bash
   export ANDROID_HOME=$HOME/Android/Sdk
   export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools
   ```
4. Accept licenses and install the needed packages:
   ```bash
   sdkmanager --licenses
   sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
   ```

Versions used: Gradle 8.9 (wrapper), Android Gradle Plugin 8.5.2, Kotlin 2.0.20, Compose BOM 2024.09.02.
The first build downloads Gradle and dependencies, so it needs internet access.

## Build

```bash
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`.
Alternatively open the folder in Android Studio and press Run.
(VS Code works fine for editing; build from its terminal with the command above.)

## Install on the watch

A signed APK for each version can be downloaded from the repository's *Releases* page. To build it yourself, see above.

The watch is reached with `adb` over Wi-Fi (Wear OS has no USB debugging, and Bluetooth debugging is not
supported on Wear OS 3+).

1. On the watch: Settings > About watch > Software, tap *Software version* seven times to enable
   Developer options.
2. Settings > Developer options: enable *ADB debugging* and *Debug over Wi-Fi*.
3. Connect the watch to the same Wi-Fi network as your computer (it is the *watch's* own Wi-Fi that counts,
   not the phone's).
4. Pair, once (the *Wireless debugging* / *Pair new device* screen shows an IP, a pairing port and a code):
   ```bash
   adb pair <ip>:<pairing-port>      # enter the pairing code when asked
   adb connect <ip>:<port>           # the port shown on the Debug over Wi-Fi screen
   adb devices                       # the watch should be listed as "device"
   ```
5. Install:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
6. Start "HP-01" from the app list on the watch.

Troubleshooting:

- `INSTALL_FAILED_UPDATE_INCOMPATIBLE`: the installed copy was signed with another debug keystore (for
  example built on another computer). Run `adb uninstall com.example.hp01` and install again, or copy the
  same `~/.android/debug.keystore` to all build machines. Uninstalling clears the saved settings.
- The watch is not listed: the pairing/connection port changes; check the current ones on the watch.
- Several devices connected: add `-s <ip>:<port>` to the adb commands.

## Using it

The gold key is the triangle. A gold function is the legend printed **above** a key: press the triangle,
then that key. The display goes dark a while after the last key press (5 s after showing the time, 13 s
otherwise; the original used half of that to save power). Press any key to wake it.

Touch:

- Tap a key to press it (20 ms vibration; dragging away cancels the press).
- Double-tap the case or display to zoom in / out.
- Pinch or drag in the key area to zoom and pan the keys only; the display stays fully visible.
- Swipe-to-dismiss is disabled; leave the app with the hardware button.

Keys:

- Calculator: `0-9 . + - x / = % C M`. Triangle + `-` change sign, `x` exchange X/Y, `M` store.
- Time intervals: `12:34:55`, `12345:12`, `:23:45`, `::10`, `:5.6`. Dates: `12/26/76` (month/day/year).
- `T` time, `D` date, `A` alarm: show the register and load it as an operand (`T + :10 =`).
- Triangle + `T` / `D` / `A`: store the displayed value (set the time, the date, the alarm; the alarm is
  armed when stored). Triangle + `A` while the alarm is displayed toggles armed (dash in the last cell).
- `T + :10` then triangle + `A`: timer ten minutes ahead. `T + 3` then triangle + `T`: time zone change.
- `p` = PM, triangle + `p` = AM (12 h mode; a trailing dot means PM). Triangle + `.`: 12/24 h (time shown)
  or the date order M-D-Y, D-M-Y and Y-M-D (date shown; Y-M-D is an addition, the original has only the first two).
- Triangle + `:` day of week, `/` day of year, `+` 21st century (after a date entry), `/` (divide)
  hours:minutes:seconds to decimal hours, `=` decimal hours to hours:minutes:seconds.
- `S` shows the stopwatch (display stays on); `S` again starts / stops it. `R` takes a split while it runs
  and resets it when stopped.
- Timer: key in an interval (`:2:00` = 2 min), triangle + `S`, then `S` to start. It counts down, beeps at
  zero and then counts up. Zero (`0`, triangle + `S`) clears it. Triangle + `M` stores a split in memory.
- Dynamic calculations: with the stopwatch running, `S x 3 =` or `S + 3 =` (and triangle + divide, then
  `x rate =`) are recalculated once per second until a key is pressed.
- Overflow shows a flashing `9.999 99`; division by zero shows a flashing `0.`. The keyboard stays active.
- Results are kept to 7 digits after every operation, as in the original (`1 / 3 x 3 =` gives `.9999999`).
- Alarm and timer are scheduled with the system alarm manager, so they ring (beep + vibration, about 8 s)
  even when the app is closed, and are rescheduled after a reboot. With the app open it rings until a key
  is pressed.
- Time offset, date, 12/24 h, date order, alarm, stopwatch and memory are saved between runs.

The display has 9 cells (sign cell, 7 digits, dot); "." and ":" take a cell of their own, as on the original.

## Releasing (maintainers)

Releases are built and published by GitHub Actions (`.github/workflows/release.yml`) when a tag is pushed.

One-time setup: create a signing key and store it as repository secrets
(Settings > Secrets and variables > Actions).

```bash
keytool -genkeypair -v -keystore cricket-release.jks -alias cricket \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 cricket-release.jks      # paste the output into the KEYSTORE_BASE64 secret
```

Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (here `cricket`), `KEY_PASSWORD`.
Keep the keystore file safe and never commit it: if it is lost, installed copies cannot be updated.

To release a version:

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` and commit.
2. `git tag v0.9 && git push origin main v0.9` (the tag must match `versionName`, or the build fails).
3. The signed APK appears under *Releases* as `cricket-wear-v0.9.apk`.

A local signed build uses the same environment variables:

```bash
export KEYSTORE_FILE=~/cricket-release.jks KEYSTORE_PASSWORD=... KEY_ALIAS=cricket KEY_PASSWORD=...
./gradlew assembleRelease           # app/build/outputs/apk/release/app-release.apk
```

Every push to `main` also builds a debug APK (`.github/workflows/build.yml`) as a build check.

## Project layout

```
app/src/main/java/com/example/hp01/
  MainActivity.kt   activity, keeps the screen on, resume handling
  Hp01Face.kt       geometry (Geo, in photo pixels of a 534x573 HP-01 photo), colours, all drawing
  Hp01Screen.kt     Compose screen: gestures, zoom/pan, hit testing, timers and effects
  Hp01Engine.kt     pure Kotlin calculator engine (typed values, time/date arithmetic, formatting)
  Hp01Model.kt      key layout and legends, state machine, display text parsing
  Hp01Buzzer.kt     buzzer / key click and persisted settings (SharedPreferences)
  Hp01Alarm.kt      system alarm scheduling and the receiver used when the app is closed
tests/engine/       standalone JVM tests of the engine and key handling
```

All coordinates in `Hp01Face.kt` are photo pixels, so the drawing can be compared directly with a photo.

## Tests

The engine and key handling are plain Kotlin and are tested without Android (about 300 checks, including all
examples from the handbook and the patent). This needs the Kotlin command-line compiler (`kotlinc`, for
example via `sdk install kotlin` with SDKMAN) and a JDK:

```bash
tests/engine/run.sh        # prints ALL PASSED on success
```

The engine was also compared with the original HP-01 firmware (key sequences run on the real microcode,
displays diffed). That needs the HP ROM, which is not part of this repository.

## Known limitations

- The rendering is a vector approximation measured from photos, not a pixel copy.
- The alarm uses no notification; it only beeps and vibrates for about 8 seconds when the app is closed.
- Untested on watches other than the silver Samsung Galaxy Watch.

## License

MIT, see [LICENSE](LICENSE). The license covers the code only; "HP-01" and "Hewlett-Packard" are
trademarks of their owner.

## References

- HP-01 owner's handbook
- US patent 4,158,285 (Hewlett-Packard, 1979), including the firmware listing
- <https://www.hpmuseum.org/hp01.htm>
