# NetworkHelm in a browser: the gateway

A browser can only speak HTTP, while routers need TCP, SSH and UDP. So NetworkHelm in a browser reaches real routers through a gateway. The gateway is a small server: it serves the NetworkHelm page over HTTPS on port 8443, connects to the routers on behalf of the browser, and keeps the saved routers and their passwords.

**Русский:** [README.ru.md](README.ru.md)

The easiest way is to turn the gateway on in the desktop app. You can also run it on its own in Docker, as an archive with its own Java for Windows and Linux, as a jar, or in a container on a RouterOS router. The page without a gateway (on an OpenWrt router or on a static host such as GitHub Pages) is described in [app/webApp/README.md](../app/webApp/README.md).

## What works through the gateway

The gateway connects to the routers from its own computer, so the browser gets what the app gets on that computer: RouterOS over API, API-SSL, REST, SSH and port 8291 (the WinBox protocol), routers by MAC address (MAC-Telnet), OpenWrt, OPNsense, pfSense, VyOS, Keenetic, Linux hosts over SSH, and devices over SNMP and UPnP. RADIUS accounts over 8291 and MAC-Telnet work too, as do the MNDP neighbor list, the request that makes routers announce themselves, and the address scanner in the connection window.

MAC-Telnet and MNDP use layer 2 broadcasts. The gateway's computer has to be in the same network segment as the routers.

Network tools that need TCP and UDP sockets or system commands do not run on the gateway: in the browser they are marked "only in the app". When the page connects, the gateway tells it what it can do, and the page shows only that.

## In the desktop app

This way the browser works with the app's own router list and passwords. Browser access is in the app for Windows, macOS and Linux.

1. Open "Settings" and click "Access from a browser...".
2. Type a password into "Password" and "Repeat" and click "Set the password". The browser logs in as `admin`.
3. If needed, change "Port" (8443 by default) and turn on "Any address, not only the local networks" or "Ask for a code from an authenticator app". With the code on, the window shows a QR code to scan with the authenticator app.
4. Turn on "Open the access".
5. In a browser on a phone, a tablet or another computer, open one of the URLs under "Addresses". For a phone, the window shows a QR code of the first one.

The browser warns about the certificate once. Compare the SHA-256 in the browser's certificate details with the "Certificate" field in the window. While the access is open, the settings say "Open on port 8443". The next start of the app opens it again.

The browser takes the saved routers, passwords and trusted fingerprints from the app. Its own settings, workspaces and table layouts stay apart, in the `gateway` folder inside the app's data folder, together with the account, the certificate and `logins.log`.

| System | Folder |
| --- | --- |
| Windows | `%APPDATA%\NetworkHelm\gateway` |
| Windows portable build | `NetworkHelm data\gateway` next to `NetworkHelm.exe` |
| macOS | `~/Library/Application Support/NetworkHelm/gateway` |
| Linux | `~/.config/networkhelm/gateway` |

## In Docker

Every release publishes a ready image for amd64 and arm64: `ghcr.io/vasmarfas/networkhelm-gateway`. The `latest` tag points to the latest stable version, a numbered tag (for example, `1.5.0`) to that version.

```bash
docker run -d --name networkhelm-gateway -p 8443:8443 -v networkhelm-gateway:/data -e NETWORKHELM_GATEWAY_PASSWORD=<password> ghcr.io/vasmarfas/networkhelm-gateway:latest
docker logs networkhelm-gateway
```

Open `https://<computer address>:8443` and log in as `admin` with the password from `NETWORKHELM_GATEWAY_PASSWORD`. Without that variable the gateway makes up a password and prints it to the container log once. The log also shows the SHA-256 of the certificate and, if a code is asked, the `otpauth://` link.

The same with Compose, with the data in `./data` next to the file:

```yaml
services:
  networkhelm-gateway:
    image: ghcr.io/vasmarfas/networkhelm-gateway:latest
    ports:
      - "8443:8443"
    volumes:
      - ./data:/data
    environment:
      NETWORKHELM_GATEWAY_PASSWORD: "${NETWORKHELM_GATEWAY_PASSWORD}"
      NETWORKHELM_GATEWAY_HOST: "0.0.0.0"
      NETWORKHELM_GATEWAY_PORT: "8443"
      NETWORKHELM_GATEWAY_PUBLIC: "false"
      NETWORKHELM_GATEWAY_CODE: "false"
    restart: unless-stopped
```

Command-line options go after the image name: `docker run ... ghcr.io/vasmarfas/networkhelm-gateway:latest --code`. The environment variables are listed under [Options](#options).

**Data folder permissions.** On start the container gives `/data` and its files to `10001:10001`, closes the folder to everyone else and runs Java as that user. This works with a new `./data` folder and with data from an older image, and needs no mode `777`. If Compose sets `user:`, or rootless Docker restricts bind mounts, give the folder to that UID first. Otherwise the gateway stops with a message that it cannot write to the folder.

**Network.** MNDP and MAC-Telnet need layer 2 of the routers' network, which a container behind its bridge does not see. On Linux run the container with `--network host` instead of `-p 8443:8443`, otherwise the page does not offer MNDP and MAC-Telnet. With Docker on Linux the gateway sees the client's real address. Docker Desktop on Windows and macOS hands over every connection from its virtual machine's address, which is local. So there the local network filter (see [Who the gateway lets in](#who-the-gateway-lets-in)) lets in anyone who reaches the published port.

The image is built on `eclipse-temurin:21-jre` and runs as the user `networkhelm` (UID 10001). The 1.5.0 image is about 170 MB to download. In a container limited to 256 MB of memory the gateway used 130 MB.

To build the image yourself, from the repository root:

```bash
./gradlew :server:buildFatJar
docker build -t networkhelm-gateway server
```

For another processor, for example for a router:

```bash
docker buildx build --platform linux/arm64 --output type=docker,dest=networkhelm-gateway-arm64.tar server
```

The base image exists for `linux/amd64`, `linux/arm64` and `linux/arm/v7`. Instead of building the jar you can download `NetworkHelm-gateway-<version>.jar` from the releases page and put it at `server/build/libs/networkhelm-gateway.jar`.

## As an archive with its own Java

The archive holds the jar, a trimmed Java runtime and launch scripts, so there is nothing else to install. The [releases](https://github.com/vasmarfas/networkhelm/releases) page has `NetworkHelm-gateway-<version>-windows-x64.zip`, `-windows-arm64.zip`, `-linux-x64.tar.gz` and `-linux-arm64.tar.gz`, about 90 MB each. There is no ready archive for macOS, build it on a Mac (below).

On Windows, unpack the archive and run `networkhelm-gateway.bat`. The window shows the first-start password once. Closing the window stops the gateway.

On Linux, run `./networkhelm-gateway.sh` in a terminal, or install the gateway as a systemd service:

```bash
sudo mkdir -p /opt/networkhelm-gateway
sudo tar -xzf NetworkHelm-gateway-<version>-linux-x64.tar.gz -C /opt/networkhelm-gateway --strip-components=1
sudo cp /opt/networkhelm-gateway/networkhelm-gateway.service /etc/systemd/system/
sudo systemctl enable --now networkhelm-gateway
sudo journalctl -u networkhelm-gateway
```

The first-start password is in the service journal. The account, the certificate and the saved routers live in `/var/lib/networkhelm-gateway`. Add `--public` and `--code` to the `ExecStart` line of the unit file, and environment variables as `Environment=` lines.

Both scripts pass Java options from `JAVA_OPTS`, for example `JAVA_OPTS=-Xmx256m`.

To build the archive yourself:

```bash
./gradlew :server:gatewayArchive
```

The archive appears in `server/build/gateway/`: `NetworkHelm-gateway-<version>-<system>.zip` on Windows, `.tar.gz` on Linux and macOS. The Java runtime comes from the JDK that runs the build, so each system's archive is built on that system.

## As a jar

You need Java 17 or newer, on x86 17.0.21.1, 21.0.13.1, 25.0.5.1 or later: earlier builds have CVE-2026-114938 in the Base64 decoder, the gateway warns about it at the start, and on such a Java it runs as `java -XX:-UseBASE64Intrinsics -jar networkhelm-gateway.jar`. The jar with the page inside is on the releases page (`NetworkHelm-gateway-<version>.jar`, about 55 MB), or build it from source:

```bash
./gradlew :server:buildFatJar
java -jar server/build/libs/networkhelm-gateway.jar
```

Run the jar from a terminal. The first-start password is printed once, and a double click on the jar in Windows has no console, so the password is lost. Or set it beforehand in `NETWORKHELM_GATEWAY_PASSWORD`.

## In a container on a RouterOS router

You need RouterOS 7 with the `container` package, an arm, arm64 or x86 router with an attached disk, and about 150 MB of free memory. The unpacked image takes about 320 MB of disk. arm32v5 routers (hEX Refresh), MIPS and PowerPC cannot run the gateway. Before RouterOS 7.21.2 a container cannot write to its mounts as an ordinary user, so there add `user=0` to the container.

1. Allow containers: `/system/device-mode/update container=yes`. Then confirm with the reset button or a cold reboot, as the router asks.
2. Create a network for containers:

   ```
   /interface/veth/add name=veth-networkhelm address=172.17.0.2/24 gateway=172.17.0.1
   /interface/bridge/add name=containers
   /ip/address/add address=172.17.0.1/24 interface=containers
   /interface/bridge/port/add bridge=containers interface=veth-networkhelm
   /ip/firewall/nat/add chain=srcnat action=masquerade src-address=172.17.0.0/24
   ```

3. Set the first-start password and the gateway folder on the disk:

   ```
   /container/envs/add list=networkhelm key=NETWORKHELM_GATEWAY_PASSWORD value="<password>"
   /container/mounts/add list=networkhelm src=disk1/networkhelm/data dst=/data
   ```

4. Build the image for the router's processor as in [In Docker](#in-docker), upload the tar to the router's disk and add the container:

   ```
   /container/add file=disk1/networkhelm-gateway-arm64.tar interface=veth-networkhelm root-dir=disk1/networkhelm/root envlists=networkhelm mountlists=networkhelm logging=yes start-on-boot=yes
   ```

   To have the gateway ask for an authenticator code, add `cmd="--code"`.
5. Wait until `/container/print` shows the container stopped (the image is unpacked), then start it: `/container/start [find interface=veth-networkhelm]`.
6. Forward the port from the router's LAN address, here `192.168.88.1`:

   ```
   /ip/firewall/nat/add chain=dstnat action=dst-nat protocol=tcp dst-address=192.168.88.1 dst-port=8443 to-addresses=172.17.0.2 to-ports=8443
   ```

Open `https://192.168.88.1:8443`. What the gateway prints is in the router log: `/log/print where topics~"container"`. The gateway reaches the router it runs on at `172.17.0.1`.

## Login

There is one account, `admin`. Its password is set at the first start by `NETWORKHELM_GATEWAY_PASSWORD`. Without it the gateway makes one up and prints it once. The gateway does not keep the password itself, so a lost password cannot be recovered. Set a new one from the computer's console, see [Password from the console](#password-from-the-console).

The gateway asks for an authenticator app code (Google Authenticator, Aegis, 2FAS and the like) when started with `--code`, and always when started with `--public`. To add the gateway to the authenticator app, log in once with the password alone: the login page shows a QR code. Until a login has accepted a code, the gateway prints the `otpauth://` link at every start.

Five failed logins from one address within ten minutes close the login from that address for ten minutes. Every attempt goes to `logins.log`. While an address is locked out, its attempts add a single line there. A browser session lasts twelve hours.

## Who the gateway lets in

Without `--public` the gateway answers only local networks: 10/8, 172.16/12, 192.168/16, 100.64/10 (CGNAT and Tailscale), IPv6 ULA and link-local, and loopback. With `--public` it answers any address and always asks for the authenticator code.

Behind a reverse proxy the gateway sees the proxy's address instead of the client's. The proxy usually sits on the same computer or in the local network, so the local network filter lets in everyone the proxy lets in. The five failed logins are then counted for everyone together: one visitor's mistakes lock out the rest. Run such a gateway with `--code` or `--public`, so that a login also needs the code. If the proxy runs on the same computer, start the gateway with `--host 127.0.0.1`, so nothing can reach it past the proxy.

The proxy talks to the gateway over HTTPS (the certificate is self-signed) and has to pass WebSocket on `/session`. It has to pass the `Host` header as the browser sent it: the gateway compares it with `Origin` and refuses the socket if they differ.

## Certificate

The first start makes a self-signed certificate, valid for ten years, for `localhost` and the computer's name and addresses. The browser warns about it once. The gateway prints the certificate's SHA-256 at every start, and the browser shows the same value in the certificate details. Compare them before you trust it.

## Password from the console

The account is changed in the console of the computer the gateway runs on, with options of the same program. The program makes the change and exits without starting the gateway. A running gateway notices the change within a few seconds and closes all sessions and open pages.

| Option | What it does |
| --- | --- |
| `--set-password` | Sets a new password of at least 8 characters. The password comes from `NETWORKHELM_GATEWAY_PASSWORD`, or, if the variable is not set, is typed twice without echo. If the gateway holds saved router passwords, the program asks for the current password and moves them to the new one. Without a terminal the current password comes from `NETWORKHELM_GATEWAY_CURRENT_PASSWORD`. If the current password is lost, press Enter: the saved router passwords go to `secrets.json.old`. If there is no account yet, the option creates it, so the password can be set before the first start |
| `--reset-password` | For a lost password. Makes up a new password and shows it once. The saved router passwords go to `secrets.json.old`: they are encrypted with the old password and cannot be opened without it |
| `--new-code` | A new authenticator secret, for example after losing a phone. Prints the `otpauth://` link, and the login page shows its QR code after the password |

```bash
java -jar networkhelm-gateway.jar --reset-password
networkhelm-gateway.bat --set-password
sudo env NETWORKHELM_GATEWAY_HOME=/var/lib/networkhelm-gateway /opt/networkhelm-gateway/networkhelm-gateway.sh --reset-password
docker run --rm -it -v networkhelm-gateway:/data ghcr.io/vasmarfas/networkhelm-gateway:latest --reset-password
```

The first line is for the jar, the second for the Windows archive, the third for the systemd service, the fourth for Docker. If the gateway uses a non-default folder, set it in `NETWORKHELM_GATEWAY_HOME`. In the desktop app the password is changed in the "Access from a browser" window with "Change".

## Options

| Option | Meaning |
| --- | --- |
| `--host`, `--port` | Address and port to listen on, `0.0.0.0` and `8443` by default. Behind a reverse proxy, `--host 127.0.0.1` |
| `--public` | Answer any address, not only local networks. The authenticator code is then always asked |
| `--code` | Ask for an authenticator app code |
| `NETWORKHELM_GATEWAY_HOST`, `NETWORKHELM_GATEWAY_PORT` | Address and port through the environment. Command-line options take priority |
| `NETWORKHELM_GATEWAY_PUBLIC`, `NETWORKHELM_GATEWAY_CODE` | `--public` and `--code` through the environment: `true` or `false`, `false` by default |
| `NETWORKHELM_GATEWAY_HOME` | The gateway folder, `~/.networkhelm-gateway` by default, `/data` in Docker |
| `NETWORKHELM_GATEWAY_PASSWORD` | The first-start password, and the new password for `--set-password` |
| `NETWORKHELM_GATEWAY_CURRENT_PASSWORD` | The current password for `--set-password` without a terminal |
| `NETWORKHELM_GATEWAY_WEB` | A folder with a build of `:app:webApp` to serve instead of the one inside the jar |
| `JAVA_OPTS` | Java options for the archive scripts |

## The gateway folder

| File | Contents |
| --- | --- |
| `gateway.json` | the account |
| `gateway.jks` | the key and the certificate |
| `known-routers` | router fingerprints |
| `schema/` | what the routers told about their menus |
| `documents/` | settings, workspaces and table layouts of the gateway's browsers |
| `secrets.json` | router passwords, encrypted with a key only the `admin` password gives |
| `sync/`, `sync-tokens.json` | device synchronisation files and their tokens |
| `logins.log` | login attempts |

## Syncing devices through the gateway

Since 1.4.0 the gateway stores encrypted synchronisation files for the app on phones and computers. The data is encrypted on the device with a key derived from the synchronisation password, and the gateway sees neither the data nor the key.

On the device open "Settings", "Synchronisation...", "Set up..." and choose the "NetworkHelm gateway" service. Enter the gateway address (`https://<address>:8443`), "Password of the gateway" and, if the gateway asks for a code, "Code of the authenticator app". The device gets a token of its own. If the gateway asks for a code but the authenticator app is not set up for it yet, log in to the gateway page in a browser first and set up the code there. A new gateway password revokes the tokens of all devices, so they have to log in again.

The gateway page itself does not synchronise and has no synchronisation button. All the gateway's browsers already work with the same data in its folder. That data and the device synchronisation files are stored separately. The desktop app with browser access open accepts device synchronisation as well.

## Directly on an OpenWrt router

An OpenWrt router with LuCI can serve the NetworkHelm page itself, without a gateway. Such a page reaches only that router, through `/ubus`. The package puts the page and the ACL file `/usr/share/rpcd/acl.d/networkhelm.json` on the router. That file gives root over `/ubus` what root has over SSH: every ubus object with its subscriptions, UCI and files. Without it the login gets only what the LuCI ACL allows.

Installation, flash space and the limits of such a page: [app/webApp/README.md](../app/webApp/README.md#on-an-openwrt-router).
