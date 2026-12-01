# Receipt OCR: build and install

An Android app that photographs a receipt and reads it on the device with RapidOCR
(PaddleOCR models + ONNX Runtime, Apache 2.0). It works offline, on Android 5.0+.

```
app/src/main/java/com/example/receiptocr/
├── MainActivity.kt    camera button, photo loading (downsampling + EXIF rotation), results UI
├── ReceiptImageView.kt  the photo with the item boxes drawn over it
├── ReceiptOcr.kt      wrapper around the RapidOCR engine
├── ReceiptViewModel.kt  loads the models and reads the photo; keeps the result across screen rotations
└── ReceiptParser.kt   groups text into rows, extracts the items and the total (EUR / NOK)
app/libs/OcrLibrary-1.3.0-release.aar   OCR engine (from RapidOcrAndroidOnnx releases)
app/models/                             PP-OCRv6 tiny models (Apache 2.0), loaded instead of the
                                        engine's own PP-OCRv3 ones (see app/build.gradle.kts)
```

---

## 1. Install the toolchain (command line, Linux)

You need three things: **JDK 17**, the **Android SDK**, and **Gradle**. Gradle comes with
the project (`./gradlew` downloads it on the first run).

### 1.1 JDK 17

```bash
# Ubuntu / Debian
sudo apt install openjdk-17-jdk-headless
# Arch
sudo pacman -S jdk17-openjdk
# Check
java -version        # must print 17.x
```

### 1.2 Android SDK command-line tools

```bash
export ANDROID_HOME=$HOME/Android/Sdk
mkdir -p $ANDROID_HOME/cmdline-tools && cd $ANDROID_HOME/cmdline-tools

# Latest link: https://developer.android.com/studio#command-line-tools-only
curl -LO https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip commandlinetools-linux-*_latest.zip
mv cmdline-tools latest
```

Add this to your `~/.bashrc` (or `~/.zshrc`), then open a new terminal:

```bash
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools
```

### 1.3 SDK packages

```bash
yes | sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

`platform-tools` contains `adb`, which installs the app on your phone.

> **Prefer a GUI?** Install [Android Studio](https://developer.android.com/studio) instead
> of steps 1.1–1.3 (it bundles the JDK and SDK), open this folder, and click **Run ▶**.
> This also works on Windows and macOS.

---

## 2. Build the APK

From the project folder:

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties   # tells Gradle where the SDK is
./gradlew assembleRelease
```

The first build downloads Gradle and the dependencies (a few minutes). The APKs are written to
`app/build/outputs/apk/release/`:

| File | For | Size |
|---|---|---|
| `app-arm64-v8a-release.apk` | almost all phones from 2017 on | ~22 MB |
| `app-armeabi-v7a-release.apk` | old or very cheap 32-bit phones | ~22 MB |
| `app-universal-release.apk` | any device, if you're not sure | ~43 MB |
| `app-x86*-release.apk` | emulators | ~24 MB |

Not sure which one fits your phone? Use the **universal** APK, or run
`adb shell getprop ro.product.cpu.abi` once the phone is connected (step 3).

---

## 3. Install it on your phone

### Option A: USB cable with adb (recommended)

1. **Enable developer options** on the phone: *Settings → About phone →* tap **Build number** 7 times.
2. **Enable USB debugging**: *Settings → System → Developer options → USB debugging*.
3. Plug the phone into the computer and accept the **"Allow USB debugging?"** prompt on the phone.
4. Check that it's detected, then install:

```bash
adb devices                      # should list your phone as "device"
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

`-r` replaces an existing install, so you can rerun this after each rebuild.

**Linux troubleshooting:** if `adb devices` shows `no permissions`, install the udev rules
(`sudo apt install android-sdk-platform-tools-common` on Ubuntu, `sudo pacman -S android-udev`
on Arch), replug the phone, and run `adb kill-server && adb devices`.

### Option B: Wi-Fi with adb (Android 11+, no cable)

*Developer options → Wireless debugging → Pair device with pairing code*, then:

```bash
adb pair <phone-ip>:<pairing-port>     # enter the 6-digit code shown on the phone
adb connect <phone-ip>:<debug-port>    # the port shown on the Wireless debugging screen
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

### Option C: copy the APK file

Send the APK to the phone (USB file transfer, email, cloud drive), open it in the phone's
file manager, and allow **"Install unknown apps"** for that app when asked.

---

## 4. Use it

Open **Receipt OCR** and tap **Take a photo of a receipt** (opens the phone's camera app) or
**Choose from gallery** (picks an existing photo; use this on emulators like Waydroid, which have no
camera: `adb push receipt.jpg /sdcard/Pictures/`). The app then shows the total, each item with its price, and the photo with a green box on each item name and a black box on each price. The currency is guessed from
the receipt's language: EUR for French, NOK for Norwegian.

To see logs or crashes while testing:

```bash
adb logcat --pid=$(adb shell pidof com.example.receiptocr)
```

---

## Known limitations

- **Recognition accuracy:** the models are PaddleOCR **PP-OCRv6 tiny** (about 1.5M parameters,
  chosen for low-end phones). Its character set covers French, Norwegian and other Latin-script
  languages (æ/ø/å, accents, €), but being the smallest tier it still misreads some characters,
  e.g. "fraîche" as "fraiche" or a final "S" as "s". The PP-OCRv6 small/medium models are more
  accurate but slower; to try one, replace the files in `app/models/` (see the notes in
  `app/build.gradle.kts`).
- **The parser is rule-based.** Tune the regexes in `ReceiptParser.kt` (`totalRegex`,
  `notItemRegex`, `nokHints` / `eurHints`) for your stores and languages.
- **Debug signing.** The release build is signed with the debug key so it installs easily. Before
  publishing on Google Play, create your own keystore (`keytool -genkeypair ...`) and set it up as a
  `signingConfig` in `app/build.gradle.kts`.
