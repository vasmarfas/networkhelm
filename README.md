# NetworkHelm

An app for setting up routers from a computer, a phone, a tablet or a browser. With MikroTik it works like WinBox: the menu on the left, windows with tabs, tables that update by themselves. Besides MikroTik it handles OpenWrt, OPNsense, pfSense, VyOS, Keenetic and Linux servers over SSH.

Free for personal, noncommercial use. No account, ads or analytics. NetworkHelm is independent of MikroTik and other router makers.

**Русский:** [README.ru.md](README.ru.md) · **Telegram chat:** [@vasmarfas_chat](https://t.me/vasmarfas_chat) · **Bugs and wishes:** [Issues](https://github.com/vasmarfas/networkhelm/issues)

![The window of an interface](.github/screenshots/interfaces-dialog.png)

## Download

The easiest way is [networkhelm.vasmarfas.com/download](https://networkhelm.vasmarfas.com/download): the page offers the file or the store for your system.

| System | Where |
| --- | --- |
| Android | [Google Play](https://play.google.com/store/apps/details?id=com.vasmarfas.networkhelm), or the APK from the [releases](https://github.com/vasmarfas/networkhelm/releases) |
| iPhone, iPad, Mac | [App Store](https://apps.apple.com/app/id6832219383) |
| Windows | [Microsoft Store](https://apps.microsoft.com/detail/9N9L8MS1M008), or the installer `windows-setup.exe`, the portable `windows-portable.zip` or the MSI from the [releases](https://github.com/vasmarfas/networkhelm/releases) |
| macOS | DMG: `macos-arm64` for Apple silicon, `macos-x64` for Intel |
| Linux | DEB, RPM or AppImage |
| Browser | [networkhelm.vasmarfas.com](https://networkhelm.vasmarfas.com) opens without installing, with made-up routers. To reach your own routers from a browser you need the gateway, see [below](#in-a-browser) |

The stores check every version for a few days, so a new version shows up on the releases page first. The notes of a release start with a table of the files: a row is the processor, a column is the system.

**The portable Windows build** needs no install. Unpack `windows-portable.zip` anywhere, a USB stick will do, and start `NetworkHelm.exe` in the `NetworkHelm` folder. Settings, routers and passwords stay next to it in the `NetworkHelm data` folder, nothing goes to the user profile or the registry. Passwords are encrypted for the Windows account and open only for the same user on the same computer. To update, unpack the new archive and move the `NetworkHelm data` folder into it. Unpacked, the app takes about 390 MB.

**The `legacy` files** are for 64-bit Windows 7 SP1 and 8. They draw the windows with the processor, without the graphics card. A user has already run them on Windows 7.

**The `arm64` files** are for Windows and Linux on ARM processors. I have not run them on such hardware yet. If you try, please tell me how it went.

### What you need to run it

- Windows 10 or newer, 64-bit. Windows 7 SP1 and 8 only with the `legacy` files. 32-bit Windows, XP and Vista are out: Skiko, the library that draws the windows, does not build for them.
- macOS 12 or newer.
- Linux on x86_64 or arm64 with glibc 2.28 or newer: Debian 10, Ubuntu 20.04, RHEL 8. The AppImage needs FUSE (`fuse3` or `fuse`), without it start the AppImage with `--appimage-extract-and-run`.
- Android 8.0 or newer, iOS 15 or newer.
- Browser: Chrome and Edge 119, Firefox 120, Safari 18.2 or newer. Browsers from about 2021 on (Chrome 85, Firefox 79, Safari 14.1) get a fallback build, which is slower.

## First connection

1. Start the app. On first launch, take the four-step tour or skip to the connection form. To try the app without a router, choose Try the RouterOS demo. Replay the tour from About, Quick start.
2. Type the address of the router: its IP address or name. A port is needed only if it is not the standard one. The app checks which ports answer, finds out the kind of device and picks the protocol.
3. Enter the user name and password of the router. Remember the password keeps it in the protected storage of the system.
4. Press Connect.

If the connection is not encrypted (the API on port 8728, HTTP, SNMP v2c), the app warns about it, and the window of the router carries a Not encrypted label. On MikroTik a click on it opens Prepare router, which turns on the encrypted API-SSL. What to turn on on the router itself, and what to do if it does not connect, is in the [guide](GUIDE.md).

![The connection window](.github/screenshots/connect-dark.png) ![The list on a phone](.github/screenshots/phone-window.png)

## What it does

**RouterOS comments.** [Encoding Migration](GUIDE.md#encoding-migration) previews old Windows text, converts selected comments to UTF-8 and keeps the original bytes for rollback. There are 13 code pages, including Korean, Japanese and Chinese.

**Device management.** Create [dashboards](GUIDE.md#device-management) for groups and platforms. Check health, resource usage, interfaces and neighbors or save configuration exports using address book entries without opening device tabs. Client details open in a separate window. The overview shows the address, port and sources. Switch to the field view to inspect individual values.

**Version 2.0.** EVA has light and dark variants. The Linux dashboard links to services, disks and logs. Network tools compare IPv4 sets and calculate tunnel MTU. The optional [assistant](GUIDE.md#assistant-and-magi) supports separate profiles, local servers (llama.cpp, LM Studio, vLLM and Ollama) and a three-model MAGI vote. The chat lives in app/shared under ui/assistant and the API clients in core under assistant.

**Windows like on the router.** A menu with search (Alt+F), windows with tabs, Apply and OK buttons. Fields, tabs and columns come from the router, so the sections of a new RouterOS version show up without an update of the app. Settings has a mode Menu and windows as in WinBox: the router itself builds the menu, the windows and their buttons, as it does for WinBox.

**Fast.** A MikroTik router logged in to before opens in under a second: 0.37 s on a virtual CHR, 0.5-0.7 s on an RB951Ui-2HnD, 0.03 s instead of 6-7 s on RouterOS 6.49. Firewall opens in 0.14 s on the RB951Ui. On a computer the app takes about 400 MB of memory at the connection window.

**Changes without risk.** Before Apply you see the command the change will run. A value the router will not take is marked before anything is sent. Safe Mode is on wherever the router supports it: if the connection drops, the router rolls the change back by itself. Where it does not, the app says so. A journal of the changes of the session, undo and redo.

**Tables.** They update live. Filter, sort, choose columns. Selected rows copy as commands of the device itself (RouterOS, OpenWrt, VyOS, Linux, OPNsense, pfSense, Keenetic), text, CSV or JSON. Any number of a table or a form goes onto a panel of charts over time, with lines of several routers, templates and export to PNG, CSV and JSON.

The [table tools](GUIDE.md#table-tools) menu saves named views, compares complete reads and shows load times. On RouterOS, open client details from a lease or an ARP row. Select an interface to see which entries refer to it.

**Terminal and files.** An SSH terminal with snippets in folders, the files of the router over SFTP with an editor, SSH tunnels, connecting through another router (ProxyJump, also from `~/.ssh/config`) or RoMON, keys from ssh-agent. The browser also has a terminal. For SNMP over SSH, the last hop needs Python 3 and UDP access to the agent.

**Many routers.** Saved connections in a tree of folders, with a panel of them beside the window of a router. The tabs of other routers keep working in the background. One search across all connected routers: by address, network, MAC or text. Comparing configurations. Import of CSV, of the WinBox address book (`Addresses.cdb`, the export of WinBox 3) and of `~/.ssh/config`, export under a master password. On a computer a router tab goes to a window of its own. MikroTik routers on the local network show up by themselves on the Neighbors tab, and a subnet can be scanned.

**OpenWrt.** Open Services, then choose Mihomo or MagiTrickle. In NH, search Mihomo servers and providers or MagiTrickle rules by domain, group and interface. Choose Web for LuCI or the service dashboard in the same window. An SSH connection can carry the page through the router. LuCI has its own sign-in. The NH draft stays in the window. Save web edits before covering or minimizing it. See [hosting on OpenWrt](app/webApp/README.md).

The app uses WebView2 on Windows, WebKit on macOS and iOS, and Android WebView on Android. On Linux the embedded view needs X11, Python 3, PyGObject, GTK 3 and WebKitGTK 4.1. In a browser the page and LuCI must share an origin. If embedding is unavailable, use the browser button. The device must be reachable from the client even when connected through a gateway.

**A configuration without the router.** A RouterOS `/export`, an OpenWrt backup, a UCI file or a Keenetic running-config opens in the same windows, and two of them can be compared.

**MikroTik tools.** Ping, Traceroute, Torch, Profile, Packet Sniffer and traffic graphs. Over port 8291 the router's own windows open.

**Network tools.** They run on the device itself and need no router: ping with a graph and a path MTU search, traceroute, port and network scanners, DNS, Whois, IP details, a speed test, Wake-on-LAN, a subnet calculator and splitter, a port reference, the vendor of a MAC, IP to HEX for DHCP options, a password generator.

**Sync between your devices.** Routers, settings, themes, snippets and tunnels travel through a Syncthing folder, a cloud (Dropbox, Google Drive, Yandex Disk, iCloud, WebDAV, S3), a Git repository or your own NetworkHelm gateway. Off by default. Only encrypted files leave the device, and the passwords of routers only with a separate box ticked.

**Themes.** Modern, Legacy in the style of WinBox 3, Material with a custom or system colour, and EVA. Each has a light and a dark palette. You can also create your own theme in the editor.

**Updates.** Click the new version in the toolbar or open About and select NetworkHelm updates. Compare versions and read the changes in the language of the app. Stable shows releases, Testing includes prereleases. Google Play can download the update in the background. Save your changes before restarting. Other stores open the product page. Direct Android and desktop builds verify the download before starting the system installer. Replace a portable copy or an AppImage manually. RouterOS has a separate window for checking and updating saved routers. See the [privacy policy](privacy-policy.md).

![Themes](.github/screenshots/themes.png)

![Search across routers](.github/screenshots/router-search.png)

## Which devices it works with

| Device | What you can do | Tested on |
| --- | --- | --- |
| MikroTik RouterOS 7 | view and change | RB951Ui-2HnD on 7.25, virtual CHR 7.25, 7.17.2 and a fresh beta |
| MikroTik RouterOS 6 | view and change | CHR 6.49.23 and 6.42.12 |
| OpenWrt | view and change | 25.12 and 24.10 in virtual machines, a Wi-Fi router on 25.12 |
| OPNsense | view and change | 24.7 and 26.7 in virtual machines |
| pfSense | view and change | CE 2.7.2 in a virtual machine |
| VyOS 1.4 and newer | view and change | rolling 2026.10.23 in a virtual machine |
| Teltonika RutOS | as OpenWrt, plus an LTE window | not tested |
| Keenetic, Netcraze | view and change: the menu of the web interface, internet connections, VPN, firewall, firmware update, SMS and USSD, the command line over SSH | Keenetic Launcher (KN-1221) with KeeneticOS 5.1.6 and 5.1.8 |
| Linux over SSH | view and change: system monitor, network and routes, firewall and tracked connections, disks, services and packages, VPN, proxies, Docker and Podman, Proxmox VE | Debian 12, Ubuntu 24.04, Fedora 44, Rocky Linux 9, Alpine 3.24, Arch Linux, openSUSE Leap 16 |
| MikroTik SwOS | view ports, traffic, learned MAC addresses and system data over SNMP v2c, open the switch web interface for configuration | swos.demo and an SNMP test agent |
| SNMP | find what an agent has, view and change values, create and delete table rows | a Wi-Fi router, net-snmp in a virtual machine |
| UPnP, TR-064 | view only | UPnP on a Wi-Fi router, TR-064 not tested |

Not tested means the code passed tests on answers written from the maker's documentation, and I had no real device. If you have one, please tell me how it went: [SUPPORT.md](SUPPORT.md). Each device, and what to turn on on it for a connection, is described in the [guide](GUIDE.md).

The app connects to MikroTik over the WinBox port 8291, over the API with or without encryption, over REST and SSH. A router without an IP address can be reached by its MAC address.

## In a browser

A browser cannot connect to routers by itself, so a small program has to stand between them, the gateway. The easiest way is to turn it on in the app on a computer:

1. Open Settings, Access from a browser.
2. Set a password and press Open the access.
3. In the browser of a phone, a tablet or another computer open the address this window shows.

The browser then works with the routers and passwords of that computer.

The gateway also runs on its own: as an archive with its own Java for Windows and Linux, as a jar (Java 17 or newer) or as a Docker container. An OpenWrt router can serve the page by itself, without a gateway, but then without the terminal and files. Details: the gateway in [server/README.md](server/README.md), the page without a gateway in [app/webApp/README.md](app/webApp/README.md).

## How it works

The app talks to a router through the interfaces the router publishes itself, and asks it everything it can tell about its settings. Fields and allowed values come from `/console/inspect` in RouterOS 7, OpenAPI in pfSense, LuCI forms in OpenWrt. The layout of RouterOS windows (tabs, the order and labels of fields, columns) comes from the interface descriptions the router gives its clients. Where the router does not give them, the app takes the packs in the `packs` folder.

What the console and the API do not show and WinBox does (the Resources tab, read-only columns, windows without an item in the console menu) comes over port 8291, if WinBox is enabled on the router.

The client for port 8291 is written from public descriptions of the protocol. It contains no WinBox code, files or recorded traffic.

## Building from source

Gradle downloads JDK 21 for the build and the JetBrains Runtime for the desktop app by itself. Android needs the Android SDK, iOS needs a Mac with Xcode.

If GitHub cannot assign a runner in CI or Release, [notify.yml](.github/workflows/notify.yml) checks the cause with [retry_runner.py](tools/release/retry_runner.py). The latest run on the branch gets up to seven attempts including the first. Only unassigned jobs and their dependent stages run again. A manual cancellation or any other failure stops automatic retries.

| What | Command |
| --- | --- |
| Computer | `./gradlew :app:desktopApp:run`, with Compose Hot Reload `./gradlew :app:desktopApp:hotRun --auto` |
| Android | `./gradlew :app:androidApp:assembleDebug` |
| Browser through the gateway | `./gradlew :server:run`, then `https://localhost:8443` |
| Browser without a gateway | `./gradlew :app:webApp:pagesBundle`: a page for static hosting such as GitHub Pages, with the demo routers |
| iOS | once `tools/ios/build-ssh.sh`, then open `app/iosApp` in Xcode |

One code base in Kotlin Multiplatform and Compose Multiplatform builds for all of these systems.

## Privacy, terms, support

The app sends nothing to the developer: no account, no analytics, no crash reports. What it keeps and where is in [privacy-policy.md](privacy-policy.md), the terms of use in [terms.md](terms.md), how to support the project in [SUPPORT.md](SUPPORT.md).

## License

Copyright (c) 2026 vasmarfas

The [vasmarfas Personal Use License 1.0](LICENSE) allows free personal, noncommercial use and private modifications. Only the maintainer may publish to app stores. Official builds are for personal use by default.
Commercial use, including work for an employer or client, requires prior written permission. So does distributing copies or offering a fork as a separate product, including rebranded versions, ports and rewrites based on this code.
For exceptions such as reuse with attribution or a commercial license, [open an issue](https://github.com/vasmarfas/networkhelm/issues) or email [admin@vasmarfas.com](mailto:admin@vasmarfas.com).
See [earlier contributions](NOTICE.md) and [third-party licenses](THIRD-PARTY-NOTICES.md).

For desktop builds, see the [Java source offer](THIRD-PARTY-NOTICES.md#written-offer-for-the-java-runtimes). Release workflows package the matching JDK sources with tools/release/runtime_sources.py.

## Contributing

Pull requests are welcome. We credit authors in the commit history and the [contributors list](https://github.com/vasmarfas/networkhelm/graphs/contributors).
Read [section 5 of the license](LICENSE) and the [clean-room rules](NOTICE.md#contributing) first. Submitting a PR means accepting section 5. Check the box in the PR template to record your agreement. No separate form is needed. For a patch in an issue, explicitly confirm that you submit it for inclusion under section 5.

## Trademarks

MikroTik, RouterOS, WinBox and RouterBOARD are trademarks of SIA Mikrotīkls. OpenWrt is a registered trademark of Software Freedom Conservancy. OPNsense, pfSense, VyOS, Keenetic, Netcraze, Teltonika and FRITZ!Box belong to their owners. NetworkHelm is an independent project: none of them is affiliated with it, endorsed it or sponsors it.
