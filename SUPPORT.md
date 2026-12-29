# Support the Project

NetworkHelm is free for personal, noncommercial use. If you want to help, here is how.

## Donations

**Boosty:** https://boosty.to/vasmarfas/donate

**TON / USDT (TON):**

```
UQCYtzsovMRC1vFrXxxDXFlIetj7N_0KKHEwsJVaxKROYzNS
```

## Leave a Review

A review in [Google Play](https://play.google.com/store/apps/details?id=com.vasmarfas.networkhelm), the [App Store](https://apps.apple.com/app/id6832219383) or the [Microsoft Store](https://apps.microsoft.com/detail/9N9L8MS1M008) helps other people find the app.

## Report a Router

Some devices I could test only in virtual machines or not at all:

- Teltonika RutOS and TR-064: written from the makers' documentation, never met a real device.
- OPNsense, pfSense and VyOS: virtual machines only.
- Keenetic and Netcraze: one Keenetic Launcher (KN-1221).
- Windows on ARM and Linux on ARM: the `arm64` files have not run on such hardware.

If you run one of them, open an [issue](https://github.com/vasmarfas/networkhelm/issues) with the model, the firmware version and what worked or did not. That helps more than anything else. Leave addresses, passwords and keys out of it.

## If the App Does Not Start

When the desktop app fails to start, it writes the cause to `NetworkHelm-startup-error.log` in the temporary folder: `%TEMP%` on Windows (paste it into the address bar of Explorer), `/tmp` on Linux. When a window stops on an error, the app writes it to `NetworkHelm-error.log` in the same folder and shows the full path before it closes.

Attach the file to an issue, with the version of the system and whether it runs in a virtual machine.

If the installer says the program does not support this version of Windows, you have Windows 7, 8 or 8.1. The usual files need 64-bit Windows 10 or newer. For 64-bit Windows 7 SP1 and 8 take the files marked `legacy`.

## Contact

- Questions and suggestions: the [issue tracker](https://github.com/vasmarfas/networkhelm/issues). The usual failures are in the section "When something does not work" of the [guide](GUIDE.md), look there first.
- Chat: https://t.me/vasmarfas_chat
- News about releases: https://t.me/vasmarfas_channel
- For permission to use the app at work or redistribute it, [email vasmarfas](mailto:admin@vasmarfas.com) or [open an issue](https://github.com/vasmarfas/networkhelm/issues).
