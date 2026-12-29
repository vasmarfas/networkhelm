# Terms of Use

Last updated 29 December 2026

These terms cover the NetworkHelm apps for Windows, macOS, Linux, Android and iOS, the web app and the browser gateway. By installing or using the app you agree to them. The [vasmarfas Personal Use License 1.0](LICENSE) governs the use and distribution of the covered code and builds. See [NOTICE.md](NOTICE.md) for earlier contributions and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for third-party components. These terms do not withdraw existing permissions.

For the Java runtime included with a desktop or gateway package, see the [source offer](THIRD-PARTY-NOTICES.md#written-offer-for-the-java-runtimes) and [release files](https://github.com/vasmarfas/networkhelm/releases).

## What the app is

NetworkHelm reads and changes the configuration of network devices you connect it to: routers on MikroTik RouterOS, OpenWrt and its derivatives, OPNsense, pfSense, VyOS, Keenetic and Netcraze, Linux hosts over SSH, and devices that answer SNMP, UPnP or TR-064. It runs commands in their terminals, transfers files to and from them, opens SSH tunnels through them, and, if you turn it on, serves itself to a browser through its gateway.

## Acceptable use

- Use the app only with devices you own or are authorized to administer. Connecting to, scanning or changing devices without permission may be unlawful where you are.
- The subnet scan and the discovery of neighbours are for networks you administer.
- Do not use the app, its gateway or its tunnels to reach, attack or overload systems of other people.
- Personal, noncommercial use is free. Ask for written permission before using NetworkHelm for business operations, including administering an employer's network.

## Forks and modified builds

You may change your own copy and fork the repository to prepare a pull request. Outside the permissions in [LICENSE](LICENSE), distributing original or modified copies requires separate written permission, even for free or under another name. You may share links to official releases.

## Your configuration is your responsibility

A change to a router can cut you off from it or from the network: a firewall rule, an address, a route, a disabled interface. Safe Mode and the rollback the app offers on some systems (Safe Mode of RouterOS, the rollback of `uci apply` on OpenWrt, commit-confirm on VyOS, the rollback of OPNsense) reduce that risk but do not remove it, and not every system has one. Writes to pfSense, a reboot, a firmware upgrade or a package installation cannot be taken back by the app. Keep a backup of the configuration before larger changes.

Unencrypted protocols (the RouterOS API on port 8728, HTTP, SNMP v2c, UPnP) send the password and the data in the clear. The app marks them. Using them is your choice.

## No warranty

The app is provided as is, without warranty of any kind, express or implied, including fitness for a particular purpose. Support for a platform does not mean every version, model or configuration of it was tested: several platforms were written from their public documentation and checked against simulated answers only, as the changelog and the documentation say.

## Limitation of liability

To the extent the law allows, the developer is not liable for any damage that results from using the app or from being unable to use it, including lost access to devices, interrupted networks, lost configuration or data, and costs of recovery.

## Trademarks

MikroTik, RouterOS, WinBox and RouterBOARD are trademarks of SIA Mikrotīkls. OpenWrt is a registered trademark of Software Freedom Conservancy. OPNsense, pfSense, VyOS, Keenetic, Netcraze, Teltonika, GL.iNet, FRITZ!Box and other names belong to their owners. NetworkHelm is not affiliated with, endorsed by or sponsored by any of them. The names appear only to say which devices the app works with.

## Changes

A change to these terms is published in this file in the repository, with a new date at the top.

**Developer:** vasmarfas
For permission requests, [email vasmarfas](mailto:admin@vasmarfas.com) or [open an issue](https://github.com/vasmarfas/networkhelm/issues).
