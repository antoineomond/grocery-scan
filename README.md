# Grocery scan

A simple Android app for low end phones that uses [RapidOCR](https://github.com/rapidai/rapidocr) on-device to scan a receipt and gather articles and prices from it. Each article is highlighted along with its price. The application uses tiny versions of the [PP-OCRv6](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv6/PP-OCRv6.en.md) models ([PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) model, 1.5M parameters). The models use the ONNX Runtime and are licensed Apache 2.0. The application should work down to Android 5.0.

# Hardware tested
- [Crosscall Action-X3](https://www.devicespecifications.com/en/model/05854d24): Android 7.1.2, Qualcomm SoC 430, 8 core Cortex-A53 @ 1.4GHz, 3GB RAM, 32GB storage, rear camera 12M px @ 24 fps
- [Motorola e14](https://www.gsmarena.com/motorola_moto_e14-13148.php): Android 14, Unisoc T606 Soc, 2 cores Cortex A75 & 6 cores Cortex-A55 @ 1.6 GHz, 2GB RAM, 64GB storage, rear camera 13M px 1080p @ 30 fps

# Install the apk on the phone
The app isn't distributed on the play store. Deploying the app on the phone requires [`adb`](https://developer.android.com/tools/adb) and USB. Enable USB debugging on the phone (in developer options), then plug the phone and accept the prompt asking to allow USB debugging. Check that the device is detected by running `adb devices`.

Install the apk on the phone by running the following:
```bash
adb install -r app/build/outputs/apk/release/app-universal-release.apk
```

`-r` replaces an existing install, so you can rerun this after each rebuild.

Note that the repo also separates releases for 64-bits and 32-bits devices. `universal` contains both. The 64-bits version is `app-arm64-v8a-release.apk` and 32-bits version is `app-armeabi-v7a-release.apk`. You can find the abi of your phone by running `adb shell getprop ro.product.cpu.abi` once the phone is connected in USB. 

# Usage
Open the "Receipt OCR" app and tap "Take a photo of a receipt" (opens the phone's camera app). The "Choose from gallery" option is for debugging purpose only. The app should show the total, each item with its price, and the photo with a green box on each item name and a black box on each price. The currency is guessed from the receipt's language: EUR for French, NOK for Norwegian. English receipts or receipts with another language/currency aren't supported yet.

# Building from source
## Install the toolchain
Install the JDK 17
```bash
# Ubuntu / Debian
sudo apt install openjdk-17-jdk-headless
# Arch
sudo pacman -S jdk17-openjdk
# Check
java -version        # must print 17.x
```

Install the Android SDK
```bash
export ANDROID_HOME=$HOME/Android/Sdk
mkdir -p $ANDROID_HOME/cmdline-tools && cd $ANDROID_HOME/cmdline-tools

# Latest link: https://developer.android.com/studio#command-line-tools-only
curl -LO https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip commandlinetools-linux-*_latest.zip
mv cmdline-tools latest
```

Update PATH

```bash
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools
```


Install the SDK packages
```bash
yes | sdkmanager --licenses
sdkmanager "platforms;android-35" "build-tools;35.0.0"
```

`platform-tools` contains `adb`, which installs the app on your phone. add `"platform-tools"` to the command if you don't have `adb` installed on your system.

## Build the APK

From the project folder:

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties   # tells Gradle where the SDK is
./gradlew assembleRelease
```

The first build downloads Gradle and the dependencies. The APKs are written to
`app/build/outputs/apk/release/`:

| File | Target | Size |
|---|---|---|
| `app-arm64-v8a-release.apk` | 64-bits ARM devices | ~22 MB |
| `app-armeabi-v7a-release.apk` | 32-bit ARM devices | ~22 MB |
| `app-universal-release.apk` | any device, if you are not sure | ~43 MB |
| `app-x86*-release.apk` | x86 phone emulators (e.g., waydroid) | ~24 MB |

