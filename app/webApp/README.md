# NetworkHelm in a browser: the page without a gateway

The NetworkHelm page runs in a browser in three forms:

- Through a gateway. The gateway connects to the routers on behalf of the browser, and almost everything the app has is there. It is described in [server/README.md](../../server/README.md).
- On an OpenWrt router. The router serves the page itself, and the page reaches only that router.
- On a static host: https://networkhelm.vasmarfas.com/ on GitHub Pages, or a copy of your own. There is no server behind the page, every request goes from the browser itself. This is where the demo routers live.

This file is about the last two. Without a gateway a browser sends only HTTP, so some protocols are out of reach, see [What a page without a gateway cannot do](#what-a-page-without-a-gateway-cannot-do).

**Русский:** [README.ru.md](README.ru.md)

## On an OpenWrt router

An OpenWrt router with LuCI (uhttpd with its ubus module, and rpcd) can serve NetworkHelm itself. The page reaches only that router, through `/ubus` of the same address, with the router's own login. The connection list already holds this router with the user root.

Build the package and install it on the router:

```bash
./gradlew :app:webApp:openWrtPackage
scp -O app/webApp/build/openwrt/networkhelm-openwrt-<version>.tar.gz root@192.168.1.1:/tmp/
ssh root@192.168.1.1 'rm -rf /www/networkhelm && tar -xzf /tmp/networkhelm-openwrt-<version>.tar.gz -C / && rm /tmp/networkhelm-openwrt-<version>.tar.gz && /etc/init.d/rpcd reload'
```

Then open `http://192.168.1.1/networkhelm/` or `https://192.168.1.1/networkhelm/`.

The package takes 19 MB of flash, 6 MB to copy. Check the free space first: `df -h /overlay`. A router with 16 MB of flash in total has no room for it. The package carries only the WebAssembly build, without the JavaScript fallback, so the browser needs WebAssembly GC support.

The package also installs the ACL file `/usr/share/rpcd/acl.d/networkhelm.json`. It gives root over `/ubus` what root has over SSH: every ubus object with its subscriptions, UCI and files. Without it the login gets only what the LuCI ACL allows, and some windows answer "Permission denied". A firmware upgrade keeps the page and the ACL if `/www/networkhelm` and the ACL file are listed in `/etc/sysupgrade.conf`.

What such a page does not have:

- A terminal and files. They need SSH, which a browser cannot open.
- LuCI application windows. They need a JavaScript engine of their own, which only the app and the gateway have.
- Synchronisation.

The saved routers and settings stay in the browser. A password is kept until the page is closed.

## On a static host

`./gradlew :app:webApp:pagesBundle` builds the bundle for a static host into `app/webApp/build/pages`. The release publishes it at https://networkhelm.vasmarfas.com/ (GitHub Pages).

The page keeps the saved routers and settings in the browser's `localStorage`. Saved passwords are there too, encrypted with a WebCrypto key that never leaves IndexedDB. The bundle has a web app manifest and a service worker, so a browser can install the page as an app and open it without a network. The page's files come from the network while it is there and are kept for when it is not.

The page knows its form by the `<meta name="networkhelm-mode" content="standalone">` tag in `index.html`. Only the static host bundle has it.

### Demo routers

On the first visit the connection window lists six routers, one per platform, and a Linux host:

| Host | Platform | Protocol |
| --- | --- | --- |
| `routeros.demo` | MikroTik RouterOS 7.24 | REST |
| `openwrt.demo` | OpenWrt 24.10 | ubus over HTTPS |
| `opnsense.demo` | OPNsense 25.1 | API |
| `pfsense.demo` | pfSense 2.8 | API |
| `vyos.demo` | VyOS 1.4 | HTTP API |
| `keenetic.demo` | Keenetic 5.1 | RCI |
| `linux.demo` | Debian 12 with Proxmox VE 8.2 | SSH |

They live in the page's memory and open with any password. Every connection starts from the data in `core/.../demo/`, so the next connection does not see what the previous one changed. Lists take add, edit, remove and move. Safe Mode on the RouterOS demo rolls changes back. Ping, traceroute and interface traffic answer with rows.

The addresses come from the documentation ranges (192.0.2.0/24, 198.51.100.0/24, 203.0.113.0/24), the MAC addresses from 00:00:5E:00:53:xx, the range RFC 7042 sets aside for examples. The rows of each platform carry the columns of its packs, so the windows look as they do on a real device. Menus the demo has no data for are hidden.

The RouterOS demo has rows or settings for every menu entry of RouterOS 7.24 on a hAP ax^3 with all optional packages (container, dude, iot, cmr, openflow, netinstall), and for every tab of their windows. The exception is the legacy Wireless and CAPsMAN menus. Buttons that run a command on the router (Reset Counters, Release, Make Static) are shown and do nothing.

The Linux host opens over SSH even though the page cannot speak SSH: the demo lives in the page itself. It has every Linux host window: the dashboard, interfaces, addresses, routes, sockets, services, processes, storage, packages, ufw and nftables, logs, VPN servers and clients with the connections panel (sessions count their bytes), proxies, Docker and Podman with containers, images, volumes, networks, stacks and pods, and Proxmox VE with guests, snapshots, backups and tasks. The wizards answer with the files a real host would give. What needs a live SSH channel (a container terminal, a guest console, file transfers) is not in the demo.

### Real devices

The page sends the drivers' requests through `fetch`. The RouterOS REST API, OpenWrt `/ubus` and the OPNsense, pfSense, VyOS and Keenetic APIs go out the same way as from the app. Whether the answer reaches the page is up to the browser, and it does not say which limit stopped it:

- **CORS.** A page reads an answer from another origin only if the answer allows it. The RouterOS REST API answers without `Access-Control-Allow-Origin`, and answers the browser's preflight request (the `Authorization` and `Content-Type: application/json` headers trigger one) with `503`. I checked this on RouterOS 7.26 in the lab. OpenWrt 25.12 `/ubus` answers without the header as well. Users report that `option ubus_cors '1'` in the `main` section of `/etc/config/uhttpd` turns it on, I have not tried it in the lab. I have not checked OPNsense, pfSense, VyOS and Keenetic: there are no such devices in the lab. The `allow-origin` setting of the VyOS API applies to GraphQL and not to the REST calls, as a VyOS 1.4.0 bug report says. Any of these APIs becomes readable behind a reverse proxy that answers `OPTIONS` with `204` and adds `Access-Control-Allow-Origin`, `-Headers` and `-Methods` to the answers.
- **Mixed content.** The page is served over HTTPS, so it cannot fetch `http://` addresses. The exception is `http://localhost` and `http://127.0.0.1`.
- **Certificates.** The browser checks the device certificate, and there is no way to pin its fingerprint. A self-signed certificate fails until you open the device address in the same browser and accept the warning.
- **Local network.** Recent Chrome asks for permission before a public page reaches a private network address.

If the browser does not let the page reach a device, the page shows one message that lists all these causes. They cannot be told apart further: for `fetch` all of them are the same `TypeError`.

### Synchronisation

The page synchronises the same way as the app: "Settings", "Synchronisation...". Signing in to Dropbox, Yandex Disk and iCloud opens a separate window, so the browser has to allow pop-ups. This sign-in works only at https://networkhelm.vasmarfas.com/, a copy of the page at another address cannot sign in to the clouds. Google Drive is not available on the page. A WebDAV or S3 server has to let the page in (CORS).

### Publishing

`.github/workflows/build_web.yml` builds the bundle. The release publishes it on GitHub Pages, except for prereleases, and attaches `NetworkHelm-web-<version>.zip` to the release. The archive holds the same bundle. Unpacked on any static host over HTTPS, it gives the same page. The service worker runs only over HTTPS or on `localhost`. The repository's Pages settings must deploy from GitHub Actions.

The paths in the bundle are relative, so the page also works at an address like `https://<user>.github.io/<repository>/`.

## What a page without a gateway cannot do

A browser sends only HTTP, however the page is served. These protocols are out of its reach:

| Protocol | Needed for |
| --- | --- |
| RouterOS API, API-SSL (8728, 8729) | the RouterOS binary API |
| TCP 8291 | the WinBox protocol |
| SSH, SFTP (22) | terminal, files, OpenWrt over SSH, RouterOS Safe Mode before 7.18 |
| MAC-Telnet, MNDP (UDP) | routers by MAC address, the neighbor list |
| SNMP (UDP 161) | devices over SNMP |
| SSDP (UDP 1900) | finding UPnP devices |

The connection window greys these protocols out. Direct Sockets, the browser API for TCP and UDP, exists only for installed Isolated Web Apps in Chrome, not for an ordinary page. Through a gateway all of these work: the gateway opens the connections from its own computer.
