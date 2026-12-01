# ADB on Wi-Fi — toggle for Android 4.x

Android 4.2 has **no** "adb over network" option anywhere in Settings (wireless debugging only
arrived in Android 11), and `adb tcpip 5555` does not survive a reboot. This is a three-button app
that flips the underlying system properties, so adb-over-TCP can be switched on from the phone
itself and stays on across reboots.

Written for a phone too old for anything modern (tested on a ThL W8, Android 4.2.1, API 17),
built without Gradle — see *Build*.

## What the buttons do

| Button | Effect |
|---|---|
| **ADB ON** | `persist.service.adb.enable=1`, `adb_enabled=1`, `persist.sys.usb.config=mtp,adb`, `service.adb.tcp.port=5555`, `persist.adb.tcp.port=5555`, then `ctl.restart adbd` |
| **ADB OFF** | clears both port properties, then `ctl.restart adbd`. USB is then the only way back in |
| **Restart Wi-Fi** | `svc wifi disable; sleep 3; svc wifi enable` — for when the interface is up but dead |

The status block is read live, without root: Wi-Fi IP, whether something is listening on 5555
(parsed out of `/proc/net/tcp`), both port properties, and `init.svc.adbd`.

## Why properties

The listener is created once, at adbd startup:

* `adb/adb.c:1195-1209` — adbd reads `service.adb.tcp.port`, falls back to `persist.adb.tcp.port`,
  and calls `local_init(port)` *before* its event loop runs;
* `adb/transport_local.c:165` — the socket is `socket_inaddr_any_server(port)`, i.e. bound to
  `0.0.0.0`, so it is reachable from the LAN;
* `init/init.c:494-505` — `ctl.restart` maps to stop+start of the `adbd` service;
* `init/property_service.c:261` — only `AID_ROOT` / `AID_SYSTEM` may write `ctl.*`, hence `su`.

The `persist.` copy lives in `/data/property/` and is re-read on every boot, which is exactly why
this survives a reboot and `adb tcpip` does not.

## Requirements

* Android 4.1+ (minSdk 16, targetSdk 19), root via `/system/xbin/su` — the app just runs `su -c`.
* No root manager prompt is required on a `ro.secure=0` engineering build; on a normal ROM the
  first press will ask Superuser for permission.

## Install

Grab `adb-toggle-<version>.apk` from [Releases](https://github.com/vgdh/android4-adb-on-off/releases/latest),
or build it (see *Build*).

```sh
adb install -r -f adb-toggle-<version>.apk
```

`-f` is needed on ROMs whose install location is external (`pm get-install-location` = 2);
the manifest also pins `installLocation="internalOnly"` so the app lands in `/data/app`.

## Security — read this before enabling

Android 4.2.1 predates ADB key authentication (it landed in 4.2.2). With `ro.secure=0` and
root adbd, **port 5555 is an unauthenticated root shell for anyone who can reach it**. On a flat
LAN that is every device on the network.

Scope it at the router: allow `tcp/5555` to the phone's address from your admin host only, never
from the WAN, and never behind a reverse proxy. Give the phone a DHCP reservation so the address
does not move.

## Notes from testing

* **Do not** run `stop adbd; start adbd` from an `adb shell`. The shell is a child of adbd, so
  `start` never executes and init keeps the service stopped; the device then reports `offline`
  forever and only a reboot recovers it. Use `setprop ctl.restart adbd` instead.
* This phone drops ICMP entirely, so `ping` reports 100% loss on a working device. Probe TCP
  (`nc -z`, `/dev/tcp`) instead, and read real state over adb.
* Screen-off is harmless once `settings put global wifi_sleep_policy 2` is set: tcp/5555 kept
  answering with `mWakefulness=Asleep`. Leave the default (`0`) and Wi-Fi sleeps with the screen.
* `ADB OFF` kills the very link you might be typing from — press it at the device.

## Build

No Gradle. `aapt2` → `javac -bootclasspath android-16/android.jar` → `d8` → `zipalign` → `apksigner`.
The `javac` bootclasspath is deliberately the API 16 jar, so using a newer API is a compile error
rather than a runtime crash on the device.

```sh
export ANDROID_HOME=/path/to/android-sdk   # needs build-tools;34.0.0 and platforms;android-16
./build.sh
```

`build.sh` generates a local `debug.keystore` on first run (git-ignored) and signs with it. The APK
is debug-signed: a rebuild on another machine produces a different key, and an update over an
existing install will then fail with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Keep the keystore, or
uninstall first.

## License

MIT — see `LICENSE`.
