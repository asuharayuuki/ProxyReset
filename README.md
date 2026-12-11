# ProxyReset

Android app that clears the system HTTP proxy during a genuine device boot. The app also lets the user inspect and change the proxy from its foreground interface.

- Android package: `org.eu.suisei.proxyreset`
- Gradle module: `proxyreset`
- Minimum Android version: Android 17 (API 37)
- Language and UI: Kotlin, Jetpack Compose

## Build

Install JDK 17 and Android SDK Platform 37, then run:

```powershell
.\gradlew.bat :proxyreset:assembleDebug
```

The debug APK is written to `proxyreset/build/outputs/apk/debug/`.

The app requires the system `WRITE_SECURE_SETTINGS` permission to change the global HTTP proxy. Grant it from an authorized ADB shell when needed:

```sh
adb shell pm grant org.eu.suisei.proxyreset android.permission.WRITE_SECURE_SETTINGS
```

Without that permission (and without root), proxy controls remain disabled. Boot-time behavior depends on Android delivering the boot-completed broadcast.

## Switch behavior

The app checks for root (`su` granting uid 0) when it starts; **Settings → Root → Recheck** checks again.

- **With root**, the power switch controls Xray and the proxy together, like Honoka's Xray switch:
  - *On*: stops any running Xray, runs the start command, waits until the process is still alive after a short grace period, then sets `http_proxy` to the target address. If Xray does not stay up, the proxy is cleared.
  - *Off*: clears `http_proxy`, runs the optional stop command, then stops the process (SIGTERM, then SIGKILL).
  - *Connected* means the proxy is the target address and the process is running, or, if set, the state command exits with 0. The home screen shows "Error (01)" when Xray has exited but the proxy is still set, and "Error (10)" when Xray is running but the proxy is off. Without root it shows "Permission denied".
- **Without root**, the switch only resets `http_proxy` to the default through `WRITE_SECURE_SETTINGS`. It cannot start Xray or set a proxy; editing the address only saves it.

The start, stop and state commands and the process name are set under **Settings → Xray**. The defaults match Honoka (`/data/local/tmp/xray/xray run -c /data/local/tmp/xray/config.json`, process `xray`).

## Boot reset

**Settings → Boot → Reset proxy on boot** (on by default) clears `http_proxy` once per real device boot. It is independent of root and of the switch, and uses `WRITE_SECURE_SETTINGS`. The setting is kept in device-protected storage so it is readable at `LOCKED_BOOT_COMPLETED`.

## License

See `proxyreset/LICENSE-MaterialIcons` and `proxyreset/NOTICE` for the icon attribution and license. Other source files are provided without an additional license grant.
