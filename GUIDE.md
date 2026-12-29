# Guide

This is what you need to get started: how to install the program, how to connect to a router, what to turn on at the router itself and what to do when it does not work. It does not describe each window. The program reads menus and fields from the router, and the maker explains what the settings mean, for MikroTik that is the RouterOS documentation. The project as a whole is described in [README.md](README.md).

**Русский:** [GUIDE.ru.md](GUIDE.ru.md)

## Installing

Links to the stores and files for every system are on https://networkhelm.vasmarfas.com/download, the page offers the file for your device by itself.

Direct downloads check GitHub for updates. Google Play builds check Google Play. In builds from RuStore, Microsoft Store and the App Store, open the app's store page from the About window.

### Windows

Run `windows-setup.exe` and choose whether to install NetworkHelm or run it without installing. The `/PORTABLE` switch and filenames ending in `-portable.exe` start portable mode directly. You can also unpack `windows-portable.zip` and run `NetworkHelm.exe`. NetworkHelm is also in the Microsoft Store.

If the file has no publisher signature, Windows shows "Windows protected your PC". Press "More info", then "Run anyway".

The portable version keeps settings, routers and passwords in the `NetworkHelm data` folder next to `NetworkHelm.exe` and writes nothing to the user profile.

On Windows 10 and 11, use the standard build. Files marked `legacy` are for 64-bit Windows 7 SP1, 8 and 8.1. They use CPU rendering. On Windows 10 and later the Legacy build offers a link above the connection form to the standard build of the same version. The link opens a ZIP for portable copies and the setup program for installed copies.

### macOS

Open the DMG and drag NetworkHelm into "Applications".

If the program is not signed by Apple, macOS refuses to open it on the first start. Open "System Settings", "Privacy & Security", find the message about NetworkHelm and press "Open Anyway".

When macOS asks about access to the local network, allow it. Without it the program cannot reach the routers of your network.

### Linux

DEB and RPM are installed with the package manager:

```bash
sudo apt install ./NetworkHelm-<version>-linux-amd64.deb
sudo dnf install ./NetworkHelm-<version>-linux-x86_64.rpm
```

The AppImage needs no install: make the file executable (`chmod +x`) and run it. It needs FUSE, that is `fusermount` from the `fuse3` or `fuse` package. Without FUSE run the AppImage with `--appimage-extract-and-run`.

### Android

Install the program from [Google Play](https://play.google.com/store/apps/details?id=com.vasmarfas.networkhelm), or download the APK from the releases page and open it. Android asks for permission to install from that source.

On the first connection allow "Nearby devices" for the program. Without it Android keeps the program out of the local network, and instead of a login you see "Android does not let NetworkHelm reach the local network".

### iOS

Starting with 2.1, the app moves saved data from UserDefaults to Application Support on first read. Menu descriptions are kept in Caches and can be downloaded again. If you have SwOS entries in 2.0.0, update that device before syncing it with older clients.

Install NetworkHelm from the [App Store](https://apps.apple.com/app/id6832219383), it needs iOS 15 or later. When iOS asks about access to the local network, allow it, otherwise the program cannot reach the routers.

The "Neighbors" tab, the login by MAC address and Wake-on-LAN work on iOS. For the login by MAC address (MAC-Telnet) the connection window also asks for the MAC address of the iPhone or iPad itself: iOS does not tell it to apps, and the router answers to the address the client names. It is the "Wi-Fi Address" in Settings, Wi-Fi, (i) next to the network. With a private address it differs from network to network.

What iOS does not have:

- MAC addresses and vendors in the LAN scanner. The ARP table is closed to apps.
- RDAP in Whois, IP info and the speed test. They need HTTPS with the certificate checked by the system, see [Network tools](#network-tools).

The language of the program on iOS is set in Settings, NetworkHelm, Language.

You can build the app yourself on a Mac with Xcode. Run `tools/ios/build-ssh.sh` once, then open `app/iosApp` and build the app for your device.

## First connection

Quick start opens once for a new profile. Choose Next to follow the four steps or Skip to use the connection form. Try the RouterOS demo opens a local session without a password. Open Interfaces, then search the device menu for Ping. The demo leaves the address book unchanged. To repeat the tour, open Settings or About and choose Quick start.

1. Type the address of the router. The program checks which ports answer and picks the platform and the protocol by itself.
2. Type the user and the password.
3. Press "Connect".

The fields of the window:

| Field | What to enter |
| --- | --- |
| Address | the name or IP address of the router. A blank address on a new direct RouterOS IP connection defaults to `192.168.88.1`. Enter a different address or port if needed |
| Platform | the type of device. The program recognizes it by itself and shows "recognized" next to it |
| Protocol | the way to connect. Ports that did not answer are grey |
| Port | change it only if the service on the router listens on a non-standard port |
| User, Password | the account on the router |
| Remember the password | keeps the password in the protected storage of the system |
| Group, Comment | for order in the list of saved routers. A group with `/` in it is a path of folders, for example `Moscow/Center/Office 3` |
| Via (ProxyJump) | connect through the SSH of another saved router when the one you need cannot be reached directly, as `ssh -J` does. A saved MikroTik can also be the agent of [RoMON](#romon). For SNMP v2c, v3 and SwOS the last SSH host needs Python 3. It resolves the name and sends UDP to the agent port. With v2c the last hop to the device is unencrypted |

While the login runs, the connection window shows its stages and the time of each in milliseconds: connection, login, opening the console, device info. If the login is slow, you see the stage it is stuck at. After the login a loading bar runs under the menu: reading the menu, window descriptions, warming up the windows, each stage with the number done out of the total.

### Port check

As soon as you type an address, the program tries to open a connection to each port and reads the greeting without logging in. From the answers it recognizes the type of device and picks the protocol. You can change the choice by hand.

A router that guards against password guessing may count such a check as a login attempt and block your address. Then turn off "Recognize the device and check which protocols answer while the address is typed" in "Settings".

### Saved routers

Click "Save" to add a router to the "Saved" tab. Click a row to fill the form or double-click to connect. "New" clears the selection and resets the form.

If the address and login match an existing entry, the app asks before replacing it. This also applies when you change the protocol or connect through another router. Cancel keeps the old entry and password.

Type a path in "Group" or select an existing folder and append a subfolder. Choose "No group" to clear the field.

By default, addresses and ports within a group sort numerically. For example, 192.168.250.2 comes before 192.168.250.10. For services that share an IP address, include the port in each address and put the service name in the comment. Drag the "Comment" header before the address to see names in the first column. The line between headers shows where the column will land when you release the mouse button.

The group of each router has its own column. The "In groups" checkbox next to the "Import" button puts the routers under group headers, routers without a group go last. A click on a header folds and unfolds the group. The program keeps both until the next start.

In a window 960 dp wide or more the form and the lists stand side by side at the full height of the window. The button to the right of the tabs moves the lists under the form and back. Under the form a bar divides the height between them: you can drag it, and a double click gives the form its own height back.

The "Neighbors" tab shows the MikroTik routers that announce themselves on your network. They do it every 30-60 seconds, the "Refresh" button asks them to answer at once.

### Folders

With many routers keep them in folders. The group of a router is a path of folders with slashes: `Moscow/Center/Office 3` is the folder "Office 3" in the folder "Center" inside the folder "Moscow". A group without a slash becomes a top-level folder, so a list from before stays as it was.

The "As a tree of folders" button next to the "In groups" checkbox shows the saved routers as a tree of these folders. The program keeps the choice.

- A folder shows how many routers it holds. A click opens and closes it.
- In Saved, search the table or tree by address, user, comment, group, platform or protocol. Groups with matches open for the duration of the search. Switching views keeps the query. Press Ctrl+F (Cmd+F on Mac) to focus the search field and Esc to clear it.
- A click on a router fills the form, a double click connects.
- The right mouse button or a long tap opens a menu. For a router it has "Connect", "Edit" and "Remove" (a row of the table has the same menu), for a folder "Rename". A renamed folder takes its routers and nested folders along.
- To move a router to another folder, change its group or drag it with the mouse onto the folder.

The comment of a router stands in the tree as the "Comments in tables" setting says: above the router, next to it or nowhere.

### Connections panel in the router window

In the window of a router the same tree stands on the left, in the "Connections" panel, with its own filter. The panel appears once the list has at least one saved router.

- The first button of the toolbar shows and hides the panel, the edge of the panel changes its width. The program keeps both.
- A double click opens a router in a new tab through the connection screen, as if it were picked there. A router without a saved password stops on that screen with a refused login, and you can type the password into the form.
- Routers open in tabs carry a plug mark.
- On a phone the panel is hidden. It slides over the window from the "Connections" item of the "More" menu, the "Back" button closes it.

The "Snippets" tab of the same panel holds the terminal snippets, see [Terminal snippets](#terminal-snippets).

### Importing and exporting the list

The "Import" button takes a CSV file, a file made with the "Export" button and a WinBox address book with its saved passwords: `Addresses.cdb` of WinBox 3 and 4 or a `.wbx` file exported from WinBox 3.

A WinBox address book opens in the "Import from WinBox" window: tick the entries you need. Routers already in the list start unticked. If you tick one, its group, comment and, with "Import passwords" ticked, password are updated. Passwords from the book go into the same protected storage as the passwords of saved routers. The program does not read a book locked with a password: export the list from WinBox without a password.

The button with a terminal icon next to "Import" takes the hosts of an OpenSSH config. On a computer it reads `~/.ssh/config` and the files of its `Include`, on the other platforms it asks for the file and reads no `Include` and `IdentityFile`. Each `Host` without a mask becomes a saved SSH host with its HostName, Port and User, a host without User gets the user of the computer, as in OpenSSH. A hop of ProxyJump comes in as a saved host of its own and stands in "Via (ProxyJump)" of the host behind it: `ProxyJump a,b` reaches the host through `a`, then `b`. The key of IdentityFile becomes the key of the saved host, unless a key was chosen for it before. A host already in the list keeps its own Via and comment. Blocks of `Match` are left out.

"Export" writes the saved routers and their passwords to a file sealed with a master password. Without the master password the file does not open.

### Encoding Migration

If comments look wrong after switching from WinBox 3, open Tools, then Encoding Migration. Connect over TCP 8291, SSH or the RouterOS API. In the browser, use a gateway with migration support. REST cannot guarantee access to the original bytes.

1. Scan one section or all listed sections. The window lists only comments that fail UTF-8 validation. Valid UTF-8 is left alone. If a previous edit already saved question marks in place of letters, the original text cannot be recovered from them.
2. Pick the Windows code page used when entering the comments. Common choices are CP1251 for Russian, CP949 for Korean, CP932 for Japanese, CP936 or CP950 for Chinese. Check the preview and override individual rows as needed. Stop here to read without writing.
3. Select rows and confirm. Before the first write, the app saves a copy of the selected comments in its storage. In gateway mode the copy is kept on the gateway. Avoid editing these records in another client during migration.
4. To roll back, open Backups on the same connection, choose a timestamp and rows, then confirm. Changed or missing comments are skipped. After a disconnect, scan again to check the result.

Only the comment field changes. Names, passwords and script contents stay intact. Check scripts that find rows by comment. Older clients may misread UTF-8.

### Assistant and MAGI

Click the chat icon above the connection form or on the router toolbar. On a computer the assistant opens on the right. Drag the left edge to resize it. The window button moves the chat into the workspace. You can move, minimize and maximize the window, or dock it again with the side panel icon. Devices has the same controls. On narrow screens the assistant opens as a regular window when connected to a router. Tap Assistant to return to the chat from a diagnostic result.

Create a profile for each key, even with the same provider. Check the server address before sending messages. Plain HTTP outside loopback is limited to private IP addresses without a key. Browser access also depends on the server CORS policy. The browser keeps profiles and keys in memory until you reload or close the page.

Start your local server, choose it in the profile and load the model list. The llama.cpp, LM Studio and vLLM profiles accept a server URL with a port, a URL ending in `/v1` or the full chat URL. For example, use `http://127.0.0.1:1234` for LM Studio on the same computer. The llama.cpp and vLLM profiles default to ports 8080 and 8000. On a phone, 127.0.0.1 refers to the phone itself. For another compatible service, enter the full URL including `/v1/chat/completions`.

Load available models or enter their names separated by commas. Enter Azure deployment names manually. Choose the model and supported reasoning level above the conversation. The adjacent button opens generation settings. Switching models takes effect on your next message in the same chat.

On desktop and Android, select ChatGPT, name and save the profile, then choose Sign in with ChatGPT. Authorize plan usage in the system browser. [Availability depends on the plan and workspace](https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites). No API key or CLI is required. Load available models to choose one for this account. Leaving the selection blank uses the first listed model. Sign out before deleting a profile. Create a separate profile for another account.

The desktop option "ChatGPT via Codex CLI" uses [Codex CLI](https://developers.openai.com/codex/cli/) on PATH (codex.exe on Windows). Each profile uses a separate directory and sign-in. If you have uninstalled the CLI, you can delete the profile without signing out. This does not revoke account access.

The advisor has no device access. Read only adds subnet and MSS calculators, resource usage, interface names, types and counters. The first page covers up to 32 interfaces. By default the assistant can only access the current tab. Opening chat in a separate router window selects that router. Enable All tabs to share the names of open devices and allow queries across tabs and separate windows.

A new device chat starts in Read and run diagnostics. Review the settings before sending a question. Configuration, platform reference, Context7 on supported platforms and tool windows start enabled. The app remembers disabled options on this device. All tabs and writes require separate opt-in. Try 'ping example.org', then 'run traceroute'. The probe runs on RouterOS or OpenWrt. Review any destination suggested by the model before clicking Run. Opening the results does not repeat the probe. Chat settings let you turn off automatic windows for tables and diagnostic results. Review sent data under the reply.

Include configuration shares IP addresses, routes, DNS and rule fields. Up to 40 RouterOS sections are available. The first overview covers up to 20. Large tables support search and paging. Availability depends on platform and permissions. Do not paste passwords or keys.

Platform reference fetches excerpts from official documentation. If a page is unavailable, you get a link. RouterOS topics and command pages use the [MikroTik manual](https://manual.mikrotik.com/). You can switch from Context7 to Rosetta over HTTP. The documentation search uses a preset topic without your chat or device configuration. You can also attach one UTF-8 TXT or Markdown file up to 2 MB.

Confirm changes shows the target and both values. Apply automatically allows writes on one device until the chat closes. Each answer may update one field. Device name, DNS cache size, interface comments and MTU depend on device permissions, transport and form support. The app reads back each change. If a reply is lost, check History under Devices before retrying. Models cannot execute arbitrary terminal commands.

On a computer, Enter sends and Shift+Enter adds a line. During a request the send button stops the reply. Switching profile, device or scope starts a new chat. Switching devices revokes automatic writes. Changes to other tabs always require confirmation.

Use the clock icon to search, read, resume or delete conversations. Resuming requires the same profile and starts in advisor mode. Local encrypted storage keeps up to 24 chats with up to 24 exchanges per chat. Long chats are truncated. In the browser or without encryption history stays in memory. Choose Temporary chat before the first message to exclude a chat from history. Provider retention policies still apply.

With the EVA theme, save three profiles and enable MAGI. Each profile receives the question and may incur separate charges. Melchior checks evidence, Balthasar assesses risks and Casper reviews maintainability. Two votes decide the recommendation. Writes require three identical proposals and three approvals. A missing reply, disagreement or timeout blocks the write.

Closing the window ends MAGI and revokes device access. Only the selected profile receives the next question.

### Device management

Open Devices from the connection screen or the router toolbar. Choose Sections or tap the current section name on narrow screens. Each row describes a section and opens it. Overview shows meters and Details shows individual values.

Devices opens the Dashboard when the address book has entries. Choose New dashboard to set a group, platform, widget order and sorting. Groups include subgroups. The app saves the dashboard layout locally.

Select one profile in Address book and choose Check 1. With no selection, checks apply to all visible profiles. When a filter hides every selected row, checks are disabled. Check opens up to four background connections at a time and closes each after reading. Monitor repeats the check even when the dashboard is closed. Start monitoring again after restarting the app. Open a profile separately to confirm a new key or certificate or change the password.

Open More to read interfaces and neighbors, save copies or copy a tab-separated report. The app asks before exporting the configuration. The timing includes connecting and reading the data.

When no devices are connected, choose a platform in Connected to open a local demo. The session runs in memory without an address or password. Close it and open Devices again to reset the demo or try another platform.

1. In Address book, filter by folder or address and connect to the visible selection. Up to four connections run at once. Open an entry separately to confirm trust or change a password. Changing a group only updates the address book. A path such as "Office/Floor 2" creates a nested group.
2. In Connected, select the open devices. Check reads their current state once. Monitor polls selected connections while the app runs. Set the interval and CPU and memory threshold in Alerts. Each device keeps 40 samples in memory. The event log keeps 200 events. Closing the panel leaves polling active.
3. Network map reads available neighbor tables. Filter by port or address. Select a row to open client details or the source entry. An ARP entry alone does not establish a physical link. Use the client search in Connected to check several devices.
4. Changes shows the current session journal. Replay supported settings on selected devices of the same platform. Undo needs the original values and a matching target for a list entry. Check each target and the old and new values before confirming. The app verifies each write separately. Read the device again if the connection drops. There is no group rollback.
5. Backups saves a text export where supported. Compare two exports, an export with one connection, or two live devices of the same platform. Open a copy offline to browse its contents. Exports can omit passwords and files. Keep a native device backup for recovery. The app stores the text in its credential store, which can be on the gateway in a browser. The index includes address, device name, version and time.

Open a client from ARP, DHCP, Wi-Fi and other tables with a client address. The card opens in its own window. Select a source in Overview to open that entry or switch to the field view. A matching address does not identify a person.

The Linux dashboard links to processes, services, storage and logs, subject to installed commands and access rights. Local tools compare IPv4 sets, calculate MTU, MSS and UDP payload, allocate subnets with VLSM and estimate transfer times.

### RouterOS versions of the saved routers

The "RouterOS versions" button next to "Import" (in the "Connections" panel the package button next to the tabs) opens a table of the saved RouterOS routers: address, comment, group, installed version, channel, architecture, the newest version of the channel and the state. "Check versions" logs into the selected routers, or into every row the filter shows when none is selected, with the saved passwords, four at a time, each in a session of its own, and closes each session after reading. The newest version of a channel comes from `upgrade.mikrotik.com`, once per channel and check. In the iOS app and in a browser each router checks its channel itself. A router that sees a newer version than the site shows that one.

"Update selected" asks for confirmation with the list of routers and target versions. Each router then checks for updates, downloads the new version and reboots. The table shows the progress, and after the reboot the program logs in again and shows the new version. With "Then upgrade the RouterBOARD firmware" ticked the router also gets the new RouterBOOT and one more reboot. Routers behind a jump host ("Via (ProxyJump)") are not checked. A certificate of API-SSL or REST that was not accepted yet is refused: connect to such a router once and accept it.

### Unencrypted connections

If the connection goes over a protocol without encryption (the API on port 8728, HTTP, SNMP v2c), a warning appears under the fields, and the main window carries a "Not encrypted" mark. The password and all data then cross the network in plain text. Work like that only on a network you trust. How to move MikroTik to encryption is in [MikroTik RouterOS](#mikrotik-routeros).

### A config file without a router

To look at a configuration without a router, press "Open config file" or drop the file onto the connection window. An `/export` of RouterOS, an OpenWrt backup, a UCI file or a Keenetic running-config (the output of `show running-config` or the startup-config file from the web interface) will do. The file opens in the windows of the router read-only.

### A router from the command line

On a computer the program takes a router when it starts:

- `NetworkHelm 192.0.2.1` connects the saved router with this address with its saved login. An address not in the list goes to the connection screen, with the user of `--user admin` if it is given.
- `NetworkHelm --saved "Office 3"` finds the saved router by its comment as well. `--user` chooses among saved routers with one address.
- A router whose tab is open is not connected again: its tab comes to the front.

While the program runs, a start with a router hands the router to it and ends. `--new` starts a copy of its own instead. Use it where another program embeds the window of the program it starts. The program knows MobaXterm by itself: a copy opened in a tab of MobaXterm (a File session with "Try to open the file/folder/url into a MobaXterm tab" checked) always stands alone, keeps no place of its window and closes with the tab. A start without a router opens a copy of its own, as before.

## Preparing the router

The program reaches a router through services it already has. If the service it needs is off or closed by the firewall, the connection fails, and the program says which port does not answer.

### MikroTik RouterOS

The services are listed in WinBox and in the console: `/ip service print`. Any of them will do:

| Way | Port | Notes |
| --- | --- | --- |
| TCP 8291 (the WinBox port) | 8291 | the whole interface works through it, API, REST and SSH are not needed. The program picks it first if the port answers. The group of the user needs the `winbox` and `telnet` rights (`telnet` is for the console, the Telnet service may stay off). The login over it does not work on RouterOS 6.42, pick the API there. Torch, Profile and Traceroute of RouterOS 6 need the API too |
| API-SSL | 8729 | encrypted. It needs a certificate: without one RouterOS answers with anonymous TLS, which the program does not use |
| API | 8728 | not encrypted |
| REST over HTTPS and HTTP | 443 and 80 | RouterOS 7.1 and later only, the `www-ssl` and `www` services |
| MAC-Telnet | UDP 20561 | for a router without an IP address. It needs the MAC address of the router and a shared layer 2 network (the computer and the router in one segment, with no router between them), on iOS also the MAC address of the device |

A new MikroTik usually has the login `admin` and an empty password or one printed on the sticker. If the group of the user has no rights to some section of the menu, the program marks it and says which rights are missing.

#### Moving to encryption

The "Prepare router" window turns on API-SSL and closes the open services.

1. Connect any way without encryption. If the first attempt ends with a TLS error (API-SSL is on, but there is no certificate), pick "API (8728)" in the "Protocol" list.
2. Click the "Not encrypted" mark in the main window. The "Prepare router" window opens.
3. Tick the steps you need and press "Apply".
4. From then on connect over API-SSL. The program asks about the certificate fingerprint once.

The steps of the window, each can be ticked or unticked:

- Issue a self-signed certificate and turn on API-SSL (8729).
- Allow the API through an SSH tunnel (`forwarding-enabled=local`).
- Add the user group `networkhelm` with the rights the program needs. You can make a separate user in it instead of `admin`. A group that is already there is left as it is. If the group comes from version 2.0.0 or earlier, add `winbox` and `telnet` to its rights, the login over TCP 8291 needs them.
- Turn off the plain API (8728) and Telnet. While the connection itself goes over API 8728, this step is not available, otherwise the connection would close.

#### Fast login over TCP 8291

The first login to a router over TCP 8291 reads the device info through the console of the router, and the program keeps it. The next logins check the router through the WinBox port in a few milliseconds. While the version, the packages and the rights of the user stay the same, the program takes what it kept and opens the console only when it is needed, for example for a terminal or a script.

| Router | Login through the console | Repeat login without the console |
| --- | --- | --- |
| CHR 7.25 | 0.82-0.88 s | 0.37-0.38 s |
| RB951Ui (MIPS) | 1.6-2.1 s | 0.5-0.7 s |
| RouterOS 6.49 | 6-7 s | 0.03 s |

If the fast login fails, the login goes on through the console by itself. Once a day the login goes through the console anyway, to read again what the WinBox port does not show, for example the device mode.

#### Menu and windows as in WinBox

The "Menu and windows as in WinBox" setting works only for connections over TCP 8291, it is off by default. With it the menu, the windows, their tabs, fields and buttons come only from the descriptions the router gives WinBox, and the windows read and write rows over the same port. On an RB951Ui in this mode Interfaces opens in 0.47 s, Firewall in 0.14 s.

The windows behave as in WinBox:

- Conditions from the descriptions hide a field or make it grey. A grey field waits for the field it depends on, as the ports of a rule wait for a protocol with ports.
- A field the router leaves unset opens with a plus button.
- A new entry starts with the values from the descriptions.
- On a phone, tap a row to open it. Press and hold for its menu. To select several rows, tap Select at the bottom, then tap each row. You can also tap outside the menu and continue selecting. Tap the X next to the count to clear the selection.
- In Container, press and hold a row and choose Repull, or open the row and choose Repull under Actions. Check the settings and tap Start. Shell opens a terminal in a running container. Available commands depend on the RouterOS version and connection.
- The buttons and command windows of the router are there too: Upload Backup in Cloud Backup, the Connections tab in Firewall, Password... in the row menu of a user. A command window, for example Reboot or Repull of a container, sends the command once with the fields of the form and shows the answer.

The windows and additions of NetworkHelm are not there in this mode: its log, the files and updates windows, copying as commands, quick filters, charts, links between windows and the rest.

Without the setting the windows of NetworkHelm open with all additions. Their forms take the kinds of plain fields from the descriptions and ask the console for the rest. Over TCP 8291 the windows are not warmed up after the login. Switching the setting during a session reads the menu again.

#### Expired password

If the password of the user has expired (RouterOS asks for a new one after `/user/expire-password`), the program offers to set a new one right after the login. "Skip" keeps the old one, and the router asks again at the next login. The question comes through the console of the router, so you see it over TCP 8291, SSH and MAC-Telnet, but not over the API.

#### RADIUS account

A RADIUS account is a user the router checks through a RADIUS server (`/user aaa use-radius=yes`). Over TCP 8291 and MAC-Telnet such a user logs in if "RADIUS account" is ticked in the connection window. Over API, REST and SSH the checkbox is not needed.

- The router asks the RADIUS server with MS-CHAPv2, and the server must accept it.
- The checkbox is off by default. Without it the program does not answer with MS-CHAPv2: from such an answer someone in the middle of the connection can guess the password.
- The console of the router logs in over the same connection once more. It opens on the first login to the router and later for the terminal, scripts and windows the WinBox port does not have. So the RADIUS server must allow the account two sessions at once (shared-users in User Manager) plus one for each open terminal.

#### RoMON

A router with no IP route to it is reached through RoMON of a MikroTik you can connect to, the agent. RoMON must be on at the agent and at the router behind it: `/tool romon set enabled=yes`.

1. Save the agent with its password. The program logs in to the agent over TCP 8291 even if it is saved with another protocol, so the winbox service of the agent must be on.
2. In the connection window pick "<agent>, RoMON agent" in "Via (ProxyJump)".
3. Type the RoMON ID of the router into the address, as aa:bb:cc:dd:ee:ff, or press "Find": for five seconds the agent lists the routers it reaches, as the Discovery of RouterOS does. A click on a found router puts its ID into the address. "Find" needs RouterOS 7 on the agent. With RouterOS 6 type the ID: `/tool romon print` on the router shows it as current-id.
4. The user and password are those of the router behind the agent.

The windows read the router over port 8291 of the agent, as over TCP 8291. The agent itself may stand behind a jump host. RoMON sessions of a WinBox 3 export (.wbx) come in with their agent in "Via (ProxyJump)". RoMON works on a computer, Android and iOS, not in a browser.

#### RouterOS containers

In the Container window the row menu has Shell and Log.

- Shell opens a terminal of the router with `/container/shell` in this container, `exit` returns to the console of the router.
- Log opens the Log tab with the last 100 lines of each container (RouterOS 7.20 and later). First you see the lines of this container, the others are picked in the list next to the search. Before 7.20 the router writes the output of a container only to its own log with the `container` topic, and only if logging is on for the container.

### OpenWrt

Pick the OpenWrt platform. There are two ways:

- SSH, port 22. It needs the root password or a key. On a freshly flashed router the password is set in LuCI, under System, Administration.
- ubus over HTTP (port 80) or HTTPS (port 443). It needs LuCI with the ubus module of the web server and rpcd, the login is root with its password.

With ubus, rpcd checks the permissions of the login. The [OpenWrt package](app/webApp/README.md#on-an-openwrt-router) includes a read-only ACL for selected configs and menu files. It grants no write access. Individual tables can still require additional permissions.

Open Interfaces and choose Web to see the router's own LuCI page. Sign in there separately. Choose NH to return to the table. The current tab determines the page. For example, Servers opens DNS where available, and Pools opens DHCP. To find a page directly, use OpenWrt panels in the menu or search for its name.

NH keeps your draft while you view LuCI. Save LuCI edits before leaving Web or covering its window. Over SSH the client forwards port 80 of the router. For HTTPS select Direct. With ubus it uses the protocol and port of the connection. If verification fails, the native client can accept any certificate for this window. This may let another device impersonate the router. Closing the window clears the exception. In the web client the browser handles certificates.

Open Services and select Mihomo. NH lists servers, groups and providers. Latency comes from the last measurement by the controller. In MagiTrickle search by domain, group or interface. Groups shows the rule count. Settings opens the UCI form where available. Over ubus these lists need the [package with the rpcd module](app/webApp/README.md). In Web choose LuCI or the service dashboard. The browser button needs direct access to the router.

In MagiTrickle, create, edit or remove rules and groups on the Domains and IPs and Groups tabs. Select a row and click Edit or double-click it. Move rules out of a group before deleting it. Saving applies changes immediately. If the list has changed, cancel and refresh. Editing over ubus requires write access to networkhelm-magitrickle.

The view of the menu is switched at the top of the main window: "OpenWrt view", "Unified view" (the menus the program has for any router) and "LuCI view".

### OPNsense

1. On the router create an API key: System, Access, Users, the user you need, API keys. A file with the key and the secret is downloaded.
2. Select OPNsense and enter the values after `key=` and `secret=` in "API key" and "API secret". The default port is 443.

### pfSense

Install pfSense-pkg-RESTAPI v2 on the firewall. Select pfSense in NetworkHelm and choose a sign-in method.

- For "X-API-Key", copy the key from System / REST API / Keys into "API key".
- For "Local account", use the username and password of a local user.

### VyOS 1.4 and later

1. Turn on the HTTP API and create a key: `set service https api keys id <name> key <key>`, then `commit` and `save`.
2. In the program put the key into "Password". VyOS has no user field.

Every change is applied and saved at once.

### Keenetic and Netcraze

Netcraze is the brand under which Keenetic sells routers in Russia. Both run the same KeeneticOS, and the program works with them the same way.

The program talks to the router through RCI, the HTTP interface its own web interface uses. Give the login and password of the web interface. Or leave the login empty and put an access token of KeeneticOS 5.2 (the "Users and access" section) as the password. A user with the `readonly` tag gets read-only windows.

#### Connecting from home and from the internet

From the home network the address of the router and HTTP (port 80) are enough.

From the internet the router takes HTTPS only, to HTTP it answers "403 insufficient security level". Connect to its cloud name on port 443:

- KeenDNS gives names in keenetic.link, keenetic.pro, keenetic.name and keenetic.io.
- CrazeDNS of Netcraze gives names in netcraze.link, netcraze.pro, netcraze.club, netcraze.io and crazedns.ru.

Such a name in the connection window picks Keenetic over HTTPS at once, and the program does not check the ports of the cloud. If HTTPS is forwarded to another port, the address must still be the name and not an IP: without a name in TLS the router drops the connection.

The cloud answers for one name from several nodes, and a node may present its own certificate instead of the certificate of the router. Then the program shows the window with the fingerprint and the "Trust" button again, and the connection does not drop.

#### SSH only: RCI over SSH

You can manage the router over SSH alone, without opening the web interface to the internet. Pick "RCI over SSH" in the connection window. The address and the port are those of the SSH of the router, the login and the password those of the web interface.

Over SSH the program learns the address of the home network of the router (`show interface`) and reaches RCI through an SSH tunnel to that address: the web interface of the router does not answer requests from its own loopback. The windows and the command line go over one SSH connection.

#### Menu

The menu, the windows and the fields take their names from the dictionary of the web interface of the router itself (`/assets/language/locale.<language>.json`) in the language of the program. With the program in English the menu looks like the web interface of this router: System dashboard, Internet, My networks and Wi-Fi, Network rules, Management. A field the web interface does not show, for example the error counters of an interface, has a name of its own. A router without a dictionary in the language gets English names.

The menu follows the web interface: the same five groups, the same items in the same order and with the same labels.

- Status: System dashboard, Traffic monitor (the ten clients that received and sent the most in the last three minutes, with their speed) and Wi-Fi monitor (each radio with its channel, width, channel load and clients).
- Internet: Ethernet cable (wired connections and PPPoE over them), Mobile (USB modems), DSL (line state and its settings), Wireless ISP (a connection to someone else's Wi-Fi network), all with live speed, traffic and an internet check. Other connections with tabs for VPN connections (PPTP, L2TP, SSTP and the other kinds), WireGuard and its peers, OpenVPN, IP tunnels IPIP, GRE and EoIP, and IPv6 over IPv4. Connection priorities. SMS and USSD of the modem.
- My networks and Wi-Fi: clients, access points, segments, the Wi-Fi system with extenders and settings, IntelliQoS.
- Network rules: Internet safety (content filter, DNS configuration, interception of DNS requests, DNS proxy), the firewall with IPv4 and IPv6 tabs, port forwarding with UPnP rules, routing, the KeenDNS domain name, Wi-Fi access control.
- Management: the system with firmware, time sync, configuration, LEDs and buttons. Storage and devices (USB disks with partitions). Applications: the list of web apps (VPN servers, SMB, media library, UDP proxy and others) with a mark whether the component is installed, and tabs for the OpenConnect and WireGuard servers. Users and the services they are allowed to use. Diagnostics with Ping, Traceroute and active connections. OPKG.

Windows that the web does not have as a separate page stand at the end of their groups: DHCP server and ARP in My networks, DNS and NAT in Network rules, time, resources and schedules in Management. At the bottom of the menu are Interfaces (all interfaces of the router with live speed), IPv6, the system log (the last 500 lines, then only new ones) and the command line.

An item is shown if the web would show its page to this router. The program reads the installed components (`show version`) and the mode (`show system mode`) and checks the same conditions as the code of the web:

| Component missing | What the menu does not have |
| --- | --- |
| corewireless | access points, Wireless ISP, Wi-Fi monitor and access control |
| mws | Wi-Fi system |
| USB modem components | Mobile |
| QMI and LTE modems | SMS and USSD |
| dsl and usbdsl | DSL |
| ntce | IntelliQoS |
| storage | Storage and devices |
| opkg | OPKG |
| wireguard, openvpn, ipip, gre, eoip | their tabs in Other connections |
| ndns and ddns | domain name |

In extender mode there are no internet and network rules pages.

#### System dashboard

The System dashboard has the same cards as the web:

- Internet: the connection with a speed chart once a second, address, mask, gateway, MAC address, DNS servers, KeenDNS name, content filter and traffic.
- About the system: CPU load and memory, model, KeeneticOS version, update channel and auto-update, uptime, current time, active connections, access from the internet, KeenDNS mode, service tag and serial number.
- Applications: the WireGuard and OpenConnect servers, on or off.
- My networks and Wi-Fi: home networks with their Wi-Fi and wired clients and their access points with band, channel and security.
- Network ports: the speed of each port and the provider port.
- Wi-Fi monitor: channel load of each radio, channel width, clients and temperature, the extenders of the Wi-Fi system.
- Traffic monitor: the clients that sent and received the most in the last three minutes.

All this is one request to the router, as in the web interface, so a router with a weak CPU is not overloaded. The dashboard does not show whether there is an update: the web interface asks the update server about it (`components list`), the program does not.

#### Windows from the commands of the router

All settings are built from the router itself. The program asks its CLI for the list of commands (`help`, as the web CLI does for its hints) and makes a window from each section that keeps settings: ip http, ip ssh, dns-proxy, system clock, ntp and others. Each interface has a window too, with all settings of its type: MTU, MAC, address, IPv6, ping check, schedule, rate limit, PPPoE authentication. In the menu an interface is named only by its name, for example Bridge0 or WifiMaster0/AccessPoint1, and the window by the full context, interface Bridge0.

The fields of a window are built from the commands. A command with one value becomes a text field, one with choices a list, one with several values a field for each, on and off a checkbox. The help of a command becomes the hint of the field. Commands that do something instead of keeping a value, for example a reboot or key generation, have no fields.

In the menu these windows are grouped by the first word of the section: Interfaces, IP, IPv6, DNS, Wi-Fi system, System settings, VPN and Other. A section with nothing to set, for example `cloud` or `eula`, has no window. A new KeeneticOS or another model gets its settings without a new version of the program.

For one firmware the router describes the commands the same way. So the program keeps the descriptions and the dictionary on disk by model, release and components. The first connection reads them, through the cloud in about 10 seconds, the next ones take them from disk.

#### What you can change

- Clients: name, internet access and permanent IP address. A name registers a client, deleting it forgets the client.
- Access points: SSID, password, security (none, WPA2-PSK, WPA2-PSK + WPA3-PSK, WPA3-PSK) and on or off. The access list of each point (not used, white list or black list) with the MAC addresses of registered clients. Other addresses the router rejects with "MAC address ... is unknown".
- Name and description of segments, connections and interfaces.
- IPv4 and IPv6 firewall rules. Each rule sits in the access list of its interface and direction, the way the web interface keeps them. Rules are moved by dragging, turned off and given a description.
- Port forwarding, static routes, NAT, DHCP pools and static leases, your own DNS servers.
- Users with the services they are allowed to use, the name of the router and the domain.
- New PPTP, L2TP and SSTP connections with server, user and password. Description and on or off for a connection of any kind. Connections of the other kinds are created in the web interface: for them RCI does not take a server.
- Connection priorities with description and multipath.

**Firewall rule.** Protocol: TCP, UDP, ICMP, ESP, GRE, IPv4, IPIP, the number of another protocol or a service from the list of the web, for example "TCP/22 - Secure Shell (SSH)". A service goes to the router as a protocol and a destination port. Addresses are written as 192.0.2.0/24 or a single address, an empty field means any address. Ports are written as 22, 1000-2000, <1024 or >1023. The IPv4 access lists of KeeneticOS do not keep the ICMP type and code. IPv6 rules work the same way and keep the ICMPv6 type and code.

**Port forwarding rule** is set as in the web:

- input: an interface or a subnet.
- output: this router, a registered client, another address or an interface.
- protocol from the same list as in the web: TCP, UDP, TCP/UDP, ICMP, all protocols and 41 services.
- a single port forwarded to another one, or a port range.
- schedule.

Rules are reordered by dragging and turned off with a switch.

**Provider connections** are edited as in the web: IPv4 setup (automatic, manual or not used) and IPv6, DNS servers and ignoring the DNS of the provider, MAC address, device name, MTU, 802.1x, Ping Check, a PPPoE, PPTP or L2TP tunnel over the cable with its account, and the connection priority. Wireless ISP also has the network, security and key, BSSID, the "Always on" or "On demand" mode and TTL. A modem has APN, network type and roaming.

**WireGuard** is created from the text of a .conf file or from fields with a key pair the router makes. The router parses the .conf file itself, as the web interface does when it loads a file. The router does not give out the private key: an empty field does not change it, and a separate button makes a new pair. Peers have their own list with address and port, allowed subnets, keepalive and preshared key.

**Other tunnels.** OpenVPN is created from the text of an .ovpn file. An IP tunnel is created with the address, the remote side and the source, IPv6 over IPv4 with the address of the broker.

**Schedule** is set with a line like `start 08:00 mon,tue; stop 17:00 mon,tue`, `*` means every day.

**LEDs and buttons.** For the LEDs you set the mode (all on, all off, main ones or port LEDs) with a schedule and the job of each LED. For the buttons you set the action for a press, a double press and a long press. An action the router protects, for example a reset by a long press of Reset, is only shown.

**Firmware**: channel and auto-update. "Check for Updates" asks the update server. "Update KeeneticOS" asks for confirmation, then downloads the version, writes it to flash and reboots the router.

**Modem and USB.** SMS are sent, marked as read and deleted. A USSD request waits for the answer of the operator up to a minute. A USB drive is ejected safely. DSL, OPKG and IntelliQoS are only shown.

A change applies at once, and in the same request the program asks the router to save the configuration, as the web interface does. The window for comparing configurations works with Keenetic too: the running-config is parsed by CLI sections.

The password of a user goes to the router as the same two hashes the web interface sends: MD5 of "user:realm:password" and an NT hash. VPN servers with MS-CHAP check the NT hash.

#### Command line

The command line sends each line to RCI (`parse`), as the web CLI of the router does, and prints the answer the way the CLI over SSH prints it: field names aligned at the colon, a nested block further right. The context stays between lines: `interface Bridge0`, then `description ...`, then `exit`. A long command, for example `tools ping 8.8.8.8`, prints lines as the router answers. Ctrl+C stops it on the router too.

The real CLI over SSH is open only from the home network (`ip ssh` with the private access level). If the SSH of the router is forwarded from the internet, give its address and port in the "SSH" field of the connection window, for example 192.0.2.1:2222. Then the command line goes over SSH with the login and password of the web interface. The program does not use Telnet.

#### Tested

I tested on a Keenetic Launcher (KN-1221) with KeeneticOS 5.1.8 through CrazeDNS and through SSH forwarded to port 2222. All windows and menus for the components of the router were opened. IPv4 and IPv6 firewall rules, port forwards of all kinds, a schedule and a WireGuard connection with a peer were created, changed and deleted, and after the test the configuration of the router matched the original.

The settings of the provider connections were only read on it: the owner of the router reaches the internet through them. This router has no modem, DSL or USB, so SMS, USSD, DSL and drives are not tested on a real router. I did not run a firmware install.

### Linux over SSH

Pick "Linux / SSH host" in the list of platforms. The program reads the interfaces, addresses, routes, neighbors, sockets (`ss`), storage, processes, services and log (journald or logread) of the host and changes what an administrator changes over SSH. The windows call it a host.

#### Root rights

The program runs commands that need root like this:

- as they are, if the login is root.
- through `sudo -n`, if sudo lets the user in without a password.
- otherwise through `sudo -S` with the login password. With a key login put the password into the password field as well: it goes only to sudo.

Each command through sudo leaves a line in the log of the host. So the windows that need root are read once every 30 seconds and right after a change from the program.

The table of tracked connections needs root and changes all the time. One root command answers for it as long as its tab is open, so sudo writes one line and not a line for each refresh.

The commands of the windows take no more than six SSH channels. OpenSSH opens ten on one connection (MaxSessions), the rest stay for the terminal and the files.

The terminal of the host has a button that makes a root console: it types `sudo -s` and answers sudo with the login password when sudo asks for it.

#### System monitor and sockets

The system monitor of the host shows:

- CPU load with a chart, memory and swap, load average.
- distribution, kernel, architecture, virtualization, processor, uptime.
- network: the interface of the default route with a speed chart once a second, the addresses of the interfaces, gateway and DNS.
- disks with how full they are.
- services: failed ones, how many run, how many ports listen, the firewall, whether a reboot is needed.
- the processes that take the most CPU and memory.
- who is logged in, and temperatures if the kernel gives them.

Sockets show all connections. A separate "Listening Ports" tab shows the port, address, protocol, process with PID and user, like `lsof -i` or `ss -tulnp`. Process memory is shown in KB, MB and GB.

#### Files

Files of the host opens at the root. The button with a house above the tree goes to the home folder of the login, the folder with a clock to /tmp. A link to a folder opens as a folder, so /bin and /lib of new distributions show what is in /usr/bin and /usr/lib.

#### Interfaces, addresses and routes

For interfaces you change MTU, comment and on or off. Addresses and routes are edited in place, added and removed, static neighbors are added and removed. All this goes through `ip`, that is into the running system.

The "Virtual" tab creates and removes:

- VLANs on the chosen interface, with an ID of 1-4094.
- bridges and dummy interfaces.
- tunnels to another host: GRE with or without a key, GRETAP, IPIP, SIT, VXLAN and GENEVE with a VNI and a UDP port. If the port is not set, VXLAN gets 4789, GENEVE 6081. Without a port the kernel would put VXLAN on 8472.

A tunnel without a local address takes the one the host uses to reach the remote end. Tunnels the kernel makes by itself when it loads a module (gre0, tunl0, sit0 and the like) are not shown.

The program does not turn off or remove the interface the session came through. It does not remove the address the session came to either.

#### Keeping changes after a reboot

The "Keep After Reboot" checkbox in the form writes the same change into the network configuration of the distribution, so it survives a reboot:

| Network manager | Where the change goes | Check |
| --- | --- | --- |
| NetworkManager | the connection profile (`nmcli connection modify`) | |
| netplan | its own file `/etc/netplan/90-networkhelm.yaml` | `netplan generate` |
| systemd-networkd | a `networkhelm.conf` drop-in for the `.network` file | |
| ifupdown | `post-up` and `pre-down` lines in the block of the interface | `ifquery` |

The program restarts nothing: the running system already has the change. The file is copied before the write, and if the check fails, the copy goes back. Removing an address, a route or a virtual interface removes it from the configuration too, if it is written there.

Limits:

- the program does not edit wicked, the old ifupdown format with `address` and `netmask`, and one-line netplan files.
- GENEVE is not kept in netplan and NetworkManager: they do not know it.
- where there is no manager, the checkbox answers that the change lasts until a reboot.

#### Storage

- Mounted file systems with how full they are: mount, remount and unmount.
- Disks and partitions (`lsblk`) with model, serial number and file system.
- Entries of `/etc/fstab`: a new file is checked with `findmnt --verify`, and systemd reads it again at once.
- SMART (`smartctl`): health, temperature, power-on hours, reallocated and pending sectors, wear and a short test of the chosen disk. A container has no SMART: it has no disks.

#### Log

The log of the host is split into tabs:

| Tab | What it has |
| --- | --- |
| System | the whole log |
| Kernel | kernel messages |
| Authentication | logins and sudo (facility auth and authpriv) |
| Errors | messages with level err and higher |
| Previous Boot | the log of the previous boot, if journald keeps it on disk |

Where there is journald, the program reads it (`journalctl`, then only new lines after the last one read). Without journald it reads the `logread` buffer, the files `/var/log/messages`, `/var/log/syslog`, `/var/log/auth.log`, `/var/log/secure` and `dmesg`.

On Debian and Ubuntu a login outside the `adm` and `systemd-journal` groups sees only its own lines in the log, so the program reads such a log as root. Each read through sudo itself becomes a line in the log, so these tabs refresh once every 30 seconds. A root login refreshes them on every poll. In an LXC container the kernel does not give out its messages, and the Kernel tab is empty there.

#### Firewall

The window shows what manages the rules of the host and has a tab for each tool it finds.

- ufw: rules with numbers as `ufw delete` counts them, and whether ufw is on. A new rule sets action, direction, protocol, ports, addresses, interface and comment. The settings have on or off, default policies and logging. ufw is not turned on without a rule for the port of the session: it would keep the running session and refuse the next login.
- firewalld: services, ports, protocols, sources, interfaces, port forwards and rich rules of each zone. They are added and removed at once in the running and the permanent configuration. There are also zones with target and masquerade, "Make Default", "Reload" and "Keep Runtime as Permanent". "Reload", a new target and the NAT or the port of a VPN server make firewalld read its files again, and what was only in the running configuration goes then.
- nftables: rules with handles and counters, added to a chain of a table and removed by handle. Chains with hook, priority and policy. The tables that iptables made (Docker and fail2ban work through it too) are shown and not edited here: iptables could not read them after that, and their rules are changed on the iptables tab.
- nftables sets: the sets of a table with type, flags, timeout and elements. A set is created and removed, and its form adds and deletes elements: nft changes no type, flags or timeout of a set in place.
- iptables and ip6tables: the rules of each table and chain in the order the kernel checks them. They are added at the end or at a given position. Chains with policies and counters.
- ipset: the sets of the kernel that iptables rules match with `-m set --match-set`, with type, family, timeout, options and elements. A set is created, renamed and removed, and its form adds and deletes elements. ipset changes no type, family, timeout or options of a set in place.

Rules of ufw, nftables and iptables are edited in place and reordered by dragging rows, firewalld rules are edited in place. ufw keeps the rules of IPv4 and IPv6 apart, so a rule of ufw moves among those of its family.

"Save for Boot" writes the rules where the service of the distribution takes them from:

| Distribution | File |
| --- | --- |
| Debian, Ubuntu | `/etc/iptables/rules.v4` (loaded by iptables-persistent) |
| Fedora, RHEL, openSUSE | `/etc/sysconfig/iptables` |
| Alpine | `/etc/iptables/rules-save` |
| Arch | `/etc/iptables/iptables.rules` |
| nftables | `/etc/nftables.conf`, `/etc/sysconfig/nftables.conf` or `/etc/nftables.nft` |

Where ufw or firewalld keeps the rules, they write them again on start, and the program does not save over them.

The file of nftables gets every table except those iptables made. Loading it replaces these tables alone and leaves the rules of iptables, Docker and fail2ban. nft checks the new file before it takes the place of the old one, and the file from before the first save stays beside it with `.networkhelm-old` at the end of the name.

ipset sets go to `/etc/iptables/ipsets` on Debian and Ubuntu (loaded by ipset-persistent), to `/etc/ipset.conf` on Arch and to a file for each set in `/etc/ipset.d` on Alpine. On Fedora and RHEL the ipset service (ipset-service) saves them itself, and without it they go to `/etc/sysconfig/ipset`.

The program does not install or enable the service that loads the file. When it is missing or off, the window says so after saving: a restart would leave the host without these rules.

On Alpine the nftables service empties the whole ruleset as it stops, and the iptables service then saves what is left. A host that needs both has `SAVE_ON_STOP="no"` in `/etc/conf.d/iptables` and `/etc/conf.d/ip6tables`.

#### Connection tracking

The "Connections" tab of the firewall window lists the connections the kernel tracks: those of the host itself and those it passes on, with their NAT. An open tab refreshes every three seconds.

- Src. and Dst. show the original addresses and ports. Reply Src. and Reply Dst. show the return path after NAT. Both directions are in the table and on the General tab.
- Direction says if a connection comes in, goes out, passes through the host or stays inside it. The quick filter above the table shows one of them.
- Process is the program on the host that holds the connection, with its PID. A connection the host only passes on has none.
- Rates, bytes and packets are counted each way. The kernel does it only when told to, and only for connections that start after that. Where it does not count, the "Count Traffic" button turns it on until a reboot.

Click the flag in the column header to see the key. The Flags tab shows each value for one connection. The filter accepts yes and no. An unknown value matches neither.

| Flag | Meaning |
| --- | --- |
| S | the other side has answered |
| A | assured, the kernel drops other entries first when the table fills up |
| C | confirmed, in the main connection tracking table |
| F | Netfilter flow offload |
| H | hardware offload |
| s | NAT has changed the source |
| d | NAT has changed the destination |

Offloaded connections can omit the assured status. Labels shows the names returned by `conntrack` with `/etc/xtables/connlabel.conf` on the host. They are read-only. Connection Mark accepts decimal and hexadecimal values in filters.

The mark of a connection is set in its form, as a decimal number or in hexadecimal. The rules of the host read it as `ct mark` in nftables and `-m connmark` in iptables. A removed connection is only forgotten by the kernel, and its next packet goes through the rules like the first one. The connection of the session itself is not removed. On a host with ufw, "New UFW Rule" in the menu of a row opens a rule with the protocol, the source address and the destination port of the connection.

The "Tracking" button opens the settings of the kernel: the limit of the table, what is counted, the timeouts, and how many connections were dropped. A limit below the number of connections tracked now is refused, since the next login would not get in. "Keep After Reboot" writes the changed settings to `/etc/sysctl.d/99-networkhelm-conntrack.conf`, or all of them if nothing else is changed, and `/etc/modules-load.d/networkhelm-conntrack.conf` loads the tracking in time for them.

NetworkHelm reads the kernel table with the Netfilter utility `conntrack`. Without it, `/proc/net/nf_conntrack` provides read-only access if available. If both are missing, the table is unavailable. The install button asks for confirmation before installing `conntrack` (apt) or `conntrack-tools` on the connected Linux host through its package manager.

The kernel tracks connections only when a rule needs it: `ct state` or `-m conntrack`, NAT, ufw, firewalld, Docker. If nothing asks for it, the tab says so.

Limits:

- large tables are read in pages of 4096 connections. The host search matches text in the original rows across all pages. Press Enter or click the search button to run it. Find, sorting and column filters work on the current page. Connections can move between pages as the kernel table changes.
- pausing the table stops polling. When new connections appear, NetworkHelm checks process names with `ss` at most once every 15 seconds per page.
- conntrack sets no mark on a connection in a zone (`ct zone`).
- GRE tunnels between the same two addresses can only be removed together.

#### Change guard

The host can roll back a route or firewall change if it cuts the SSH session. The same guard covers the VPN and Docker changes described below. When saving iptables rules to disk, the app stops if the snapshot includes temporary Docker or fail2ban chains.

1. Before the change the host saves what the change touches (iptables-save, the tables of nftables, ipset save, the entry of firewalld, a copy of /etc/ufw with the default policies or of /etc/firewalld) and starts a job that puts it back in 60 seconds. A change of many ufw or firewalld rules has more time, and the restart of Docker has three minutes.
2. After the change the program runs a command over the same connection. If the host answers within 10 seconds, the job is removed.
3. Before the first firewall change the program logs in to the host once more with the same address and credentials. If that login works, it repeats it after each change: this catches a rule that keeps the running session but refuses new logins.

A change that cut the session rolls itself back within a minute, or at once when the program can log in again. If the second login is refused, the old rules come back at once, and the window says why the change did not stay. If the change fails, the saved rules also come back at once, without waiting the minute.

A change that takes longer than its time is put back by the host as well, and the window says so. If the host could not put the old state back, the window says that too and names the folder in `/tmp` where the copy stays.

A host that does not give the user a second session is checked only through its own session. Each such login leaves a line in the login log of the host.

#### Packages, services and processes

Packages work through the manager the host has: apt, dnf, yum, zypper, pacman, apk. On the "Installed" tab the "New" button installs a package by name, and "Remove" removes it. If other packages need it, nothing is removed and the window names them: choose them as well if they are to go. If a new package goes only in place of others, as ufw does in place of iptables-persistent on Debian, nothing is installed and the window names them too. On the "Updates" tab you can upgrade the chosen packages, all packages and the package lists. Each command answers with what the manager printed. A setting file you changed on the host stays as it is, and apt puts the new one beside it as `.dpkg-dist`.

On Arch, use Upgrade All. Refresh uses `checkupdates` from `pacman-contrib` with its own database. Without it, the list reflects the last local database update.

systemd and OpenRC services: start, stop, restart, reload, enable and disable at boot. Start at boot is shown in a column.

Processes: Hang Up, Terminate and Kill.

#### Proxmox VE

If the host is a Proxmox VE node (it has `pvesh`), the menu gets a Proxmox item, one window with tabs:

| Tab | What it has |
| --- | --- |
| Node | version, kernel, boot mode, uptime, processors, CPU load, IO delay, load average, memory, swap, KSM and the root disk |
| Storage | the storages of the node with used and free space |
| Virtual Machines, LXC Containers | the guests of the whole cluster with node, CPU, memory, disk and uptime |
| Snapshots | a new snapshot with name, description and, for a VM, memory, Roll Back and delete |
| Backups | backups in the active storages of the node. A new backup is made by `vzdump` into the chosen storage with mode, compression and a note, delete goes through `pvesm free` |
| Tasks | the last 50 tasks of the node with their log and a stop for a running one |
| Cluster Log | the log of the cluster |

Guests can be started and stopped: Start, Shutdown, Stop, Reboot, Suspend and Resume. The form of a guest changes the cores, the sockets of a VM, memory, the swap of a container, start at boot and the description. Console opens a terminal of the program with `qm terminal` or `pct enter`, only for the guests of this node. A VM needs a `serial0: socket` port for it, Ctrl+O leaves the console of a VM.

Everything goes through `pvesh` as root or through sudo, without API tokens. Tables are read once every 30 seconds and right after a command of the program. A command that starts a task waits up to 20 seconds for its end and on failure shows the end of the task log. `vzdump` does not wait, Tasks follows it.

The networks of the node are shown in the network windows of the host. There is no restore from a backup and no migration between nodes.

#### Tested

I tested in LXC containers with Debian 12 (ifupdown), Ubuntu 24.04, Fedora 44, Arch Linux and openSUSE Leap 16 (systemd-networkd), Rocky Linux 9 (NetworkManager) and Alpine 3.24 (ifupdown-ng, OpenRC and busybox). On each a dummy interface and an address were created with "Keep After Reboot" and removed, and after that the configuration matched the original. SMART was tested on a Proxmox node with two SATA disks. Connection tracking was tested on Debian 13 with kernel 6.12 and conntrack 1.4.8, not on the other distributions.

### VPN on a Linux host

The VPN group of the menu has a window for each VPN found on the host: WireGuard, AmneziaWG, OpenVPN, IPsec (strongSwan through swanctl), Libreswan, L2TP (xl2tpd), PPTP (pptpd), OpenConnect (ocserv), Tailscale and ZeroTier. For the host as a client there are OpenConnect Client, PPTP Connections and SSTP Client. Users holds the users of all servers at once, Connections the live sessions.

#### Installing

Overview is there on any host: each VPN, whether it is installed and which packages it needs. Install Now asks for confirmation, then installs the ticked rows with the package manager of the host and shows its output. A VPN installed this way shows in the menu at once. For a package the repositories of the host do not have, Overview names the source too, for example the Tailscale and ZeroTier repositories.

AmneziaWG is not in the packages of the distributions I tested on, and Install Now installs it by itself:

- on Ubuntu the tools come from the Amnezia PPA, elsewhere they are built from the source of the latest release.
- where the kernel module does not load (always in a container), amneziawg-go runs the tunnel through /dev/net/tun. Go from go.dev builds it. The Go archive is checked against the checksum from go.dev and removed after the build.

#### Common to all VPNs

- The [guard](#change-guard) covers bringing up a tunnel or a client of the host, NAT through ufw or firewalld, the ports a server opens in firewalld, the restart of WireGuard, OpenVPN or AmneziaWG after a change, and Tailscale and ZeroTier settings that change routes.
- NAT for the clients of a server needs ufw or firewalld. Without them NAT is done by the wg-quick interface with its hooks, and for an OpenVPN server by a separate systemd unit bound to the unit of the server.
- A new WireGuard interface and a new OpenVPN server start at once. WireGuard takes the first free port from 51820. The port of the server is opened in ufw or firewalld regardless of NAT.
- The DNS of a wg-quick interface is the DNS of the host itself, it needs `resolvconf`. DNS for the clients is set in Client DNS of their peers.
- An interface with `SaveConfig = true` is not edited: on stop wg-quick would write the running interface over the change.
- If a tunnel takes the default route of the host, the import keeps the path to the computer of this session outside the tunnel with a separate route. A new server or connection is set to start at boot only after it came up under the guard.
- Keys, passwords and preshared keys go to the host through the input of a command, never in its command line. In reads and in error texts they are shown as `(hidden)`.
- Configurations and profiles for clients open as text to copy, with a QR code if the text fits into one.

#### WireGuard

The window shows the interfaces kept by wg-quick, NetworkManager and systemd-networkd with their peers, and the ones that only run. A new interface is a wg-quick file.

New Server opens a form whose tabs the host fills in by itself:

- the next free name wgN and the first free port from 51820.
- the first network 10.N.0.0/24 that does not overlap the addresses and routes of the host.
- the address for clients: the address of the interface of the default route. A private address carries a hint that clients from the internet need a public one.
- DNS for clients, NAT, start at boot and the first client.

"Create and Start" writes the file, checks it with wg-quick, brings the interface up and shows the config of the first client with a QR code. Address, DNS and routes for the clients are set once per interface on the Clients tab.

Import Client Config takes such a config pasted or from a file and brings it up as a wg-quick interface. A config with DNS needs resolvconf on the host.

A new peer gets a key pair made on the host, a preshared key and the next free IPv4 address from the network of the interface. The private key of the client stays on the host in `/etc/wireguard/networkhelm/<interface>/<name>.key` with mode 600, so "Client Config" shows the configuration and its QR code later too. With "Keep Client Key on Host" unticked the key is deleted after the configuration is shown the first time.

"NAT for Clients" masquerades the network of the interface and opens its port through ufw or firewalld, whichever keeps the rules of the host. Where there is neither, NAT goes through PostUp and PostDown of wg-quick.

#### OpenVPN

New Server on the Servers tab makes the PKI, the server and the first client and shows its .ovpn with a QR code. Import Client Config on the Connections tab takes such an .ovpn.

A new server gets an easy-rsa PKI in `/etc/openvpn/server/<name>/` (EC P-256 keys, certificates for ten years, a CA without a password), tls-crypt, a CRL and a management socket through which the panel ends sessions.

Clients are certificates. A static address and turning a client off are written to its client config file. Deleting revokes the certificate and issues the CRL again. "Client Config" shows the `.ovpn` with the CA, certificate, key and tls-crypt inside.

A start or a restart after a change counts as failed if the service is not active after 5 seconds. Then the previous file comes back.

The Connections tab is the host as a client: an `.ovpn` already on the host is copied over, the login goes into a separate file.

#### IPsec and Libreswan

IPsec shows the connections from the `/etc/swanctl` files and creates IKEv2 servers for the clients built into Windows, macOS, iOS and Android. A server gets its own CA, a certificate for the name or address the clients come to, and users with EAP-MSCHAPv2 whose secrets are kept in one file.

- The form and the wizard of a server set the IKE and ESP proposals, DPD, rekey time, MOBIKE, IKE fragmentation, ID uniqueness, forced UDP encapsulation and when to send the certificate.
- A profile for Windows or Apple starts with a warning if the proposals do not have AES256 with SHA256 and group 14, which these clients ask for.
- Connections not made here are shown and stay as they are.
- "Start at Boot" is the start at boot of the strongSwan service, one for all connections.
- Users shows for each user an Apple profile (`.mobileconfig` with the CA), an Android profile for the strongSwan app (`.sswan`) and a PowerShell script for Windows.
- NAT for the pool goes by the IPsec policy, UDP 500, UDP 4500 and ESP are opened.
- The Clients tab connects the host to someone else's server with EAP or a preshared key, with the CA of the server and the networks that go through the tunnel.

Libreswan shows the conns from `/etc/ipsec.conf` and `/etc/ipsec.d`, but creates and edits only its own: one per file in `/etc/ipsec.d`, the preshared key in a separate secrets file. The first one starts the ipsec service, at boot too. pluto exits with code 0 even for a conn it cannot accept. So a new file stays only if `ipsec addconn` reported no error.

#### L2TP and PPTP

L2TP is a server for the clients built into Windows, macOS and iOS: xl2tpd with its own pppd file and a strongSwan connection in transport mode with a preshared key. If the key is not set, the host makes one.

- Users are lines of `/etc/ppp/chap-secrets` under the name of this server. Lines of other servers stay as they were.
- UDP 1701 is open only to what came through IPsec. In ufw this is a rule with the IPsec policy, in firewalld a direct rule that drops UDP 1701 that came in plain text, without IPsec, or a table of nft where the host has no iptables, which direct rules need.
- Stop also ends the IPsec SAs of this server.

PPTP gives the logins and traffic of its users to anyone who recorded them: MS-CHAPv2 and MPPE are broken. So the wizard creates a server only with "Insecure, Create It" ticked, and a change of the server needs "Insecure, Change It". The wizard sets addresses, DNS, NAT and the first user and answers with a script for Windows. The form of the server also sets the connection limit, MTU, MRU and LCP echo.

"PPTP Connections" connects the host to such a server with the answer of its wizard. It needs only the pptp client, pptpd is not needed on the client.

#### OpenConnect and SSTP

OpenConnect is ocserv: settings, a certificate for the name the clients come to (they pin it), and the users of the ocpasswd file. A changed file goes through `ocserv --test-config` and comes back on an error. A running server takes it with `occtl reload`, and restarts when the ports or the network change.

OpenConnect Client and SSTP Client create a systemd unit for each connection. openconnect reads the password from a file with mode 600. sstpc leaves the password to pppd, which finds it in chap-secrets.

An SSTP connection checks the certificate of the server against its CA file or the CA bundle of the system, unless Skip Certificate Check is ticked. It can send all traffic of the host into the tunnel (the path to the current session stays outside it), take the DNS of the server and set the MTU. Connect waits up to 20 seconds for the address of the tunnel. If there is none, Connect shows the end of the log of the unit.

#### AmneziaWG

AmneziaWG has a window like WireGuard, for awg-quick in /etc/amnezia/amneziawg: peers, client configs with a QR code, New Server and Import Client Config. The Disguise tab sets the obfuscation: Jc, Jmin, Jmax, S1, S2 and H1-H4, and S3, S4 and I1-I5 where the awg of the host names them (versions 1.5 and 2.0).

New Server offers the obfuscation AmneziaVPN gives a new server, in the version 1.0 form any client understands: 4-6 junk packets of 10-50 bytes, padding of 15-149 bytes, S2 not equal to S1 + 56, four own message types.

The program checks the ranges:

| Parameter | Allowed |
| --- | --- |
| Jc | 1-128 |
| Jmin, Jmax | Jmin not above Jmax, Jmax up to 1280 |
| S1 | up to 1132 |
| S2 | up to 1188 |
| S3 | up to 1216 |
| S4 | up to 32 |
| H1-H4 | from 5 to 2147483647, no overlaps |

A client config carries the obfuscation of its interface, AmneziaVPN and the AmneziaWG apps take it as a file or a QR code. A change of the obfuscation restarts the running interface under the guard. On a host with OpenRC, for example Alpine, "Start at Boot" first installs /etc/init.d/awg-quick: no package provides such a service.

#### Tailscale and ZeroTier

Tailscale shows the node, its settings and the nodes of its network.

- The node logs in only with an auth key typed into the form, to the Tailscale server or to the one given in Login Server, for example Headscale. Without a key Connect answers with a login link the user opens. Log Out ends the login.
- "Use as Exit Node" sends the traffic of the host through the chosen node.
- Besides routes, DNS, SSH and the exit node the form sets auto-update, the web interface and the operator user.
- The Firewall tab sets SNAT for subnet routes, stateful filtering and the netfilter mode.

Each Tailscale change goes through tailscale set under the guard.

ZeroTier joins networks by their ID, leaves them and sets what a network may change on the host: managed and global addresses, the default route and DNS. A network shows its routes and DNS servers. The Peers tab shows the root servers and nodes with latency and path. The Node tab sets the port, port mapping and TCP relay in local.conf, then the service restarts under the guard.

#### Users

Users is one list across all servers, like Secrets of PPP in RouterOS. A WireGuard peer by the name in its comment, an OpenVPN certificate by common name, an EAP secret, an ocpasswd user and a chap-secrets line of L2TP or PPTP count as one user if the names match.

- A new user gets what each chosen server needs, and one password for all services that take one. If no password is typed, the host makes one only for IKEv2: the EAP secret keeps the password, and it can be shown again.
- Turning a user off, taking a server from it and deleting it act on all servers where it is. An L2TP or PPTP session lasts until the client leaves by itself.
- "Client Configs" shows the configuration for each of its servers.
- "Rate Limit" is written as in RouterOS: `5M/20M` means the upload and download of the client. The limit applies to the addresses the user has as its own in WireGuard: HTB on the interface towards the client and on IFB for what comes from it. The limits are kept in `/etc/networkhelm/vpn-limits` and set again by a udev rule when the interface comes back.

#### Connections and log

Connections shows a tile for each service with port, number of sessions and speed, a speed chart and the live sessions. Sessions are read every 3 seconds:

- WireGuard and AmneziaWG peers with a handshake younger than three minutes. Their bytes count from the moment the interface came up, not from the start of the session.
- OpenVPN clients from the status file.
- strongSwan IKE SAs.
- ocserv users with the client program they report.
- accel-ppp sessions.

Disconnect turns off a WireGuard or AmneziaWG peer, so its client does not come back at once, and cuts the other sessions. "Open Peer" and "Client Config" work with the sessions of both.

The connection log takes OpenVPN and charon from the systemd journal. WireGuard and AmneziaWG keep no history, so "Install Collector" puts a script on the host that a systemd timer runs every 30 seconds, under OpenRC cron. The script writes the start, end and counters of WireGuard, OpenVPN and strongSwan sessions to `/var/lib/networkhelm/vpn-sessions.jsonl`. The log shows a day, a week or a month, totals per user, and exports to CSV.

#### Tested

I tested in LXC containers with Debian 12, Ubuntu 24.04, Fedora 44, Alpine 3.24 and Arch Linux:

- WireGuard peers, NAT and sessions in the panel.
- rate limit: with `2M/5M` 4.78 Mbit/s to the client, 1.93 Mbit/s from the client, 1.4 Gbit/s without a limit.
- strongSwan IKEv2 with Libreswan 5.4.1.
- GRE and VXLAN between Debian (ifupdown) and Ubuntu (systemd-networkd).
- Tailscale 1.98 and ZeroTier 1.16 without accounts.

Each server was also created only with the windows of the program on Debian 12, and Ubuntu 24.04 connected to it through Import Client Config. WireGuard with a split and a full tunnel, OpenVPN, ocserv with OpenConnect and AmneziaWG passed ping and HTTP. AmneziaWG went through amneziawg-go: the module does not load in a container. IKEv2 has the SA up, and ping goes over the virtual address.

L2TP reached the IPsec SA and the control connection. pppd in these containers does not open `/dev/ppp`, so L2TP, PPTP and SSTP sessions did not start. accel-ppp did not start either: it is not in the packages of the distributions.

### Proxy servers on a Linux host

#### Installing

Overview shows Squid, tinyproxy, 3proxy, Dante, shadowsocks-libev, sing-box and Xray: whether each is installed, the state of the service, the ports the process listens on and the config file. Install Now asks for confirmation, then installs the chosen rows and shows the output of the install.

- Packages are installed with one call of the manager of the host.
- Xray and sing-box, where the repositories do not have them, are installed from the latest release on GitHub, and the Packages column then shows the releases page. The release puts the program in /usr/local/bin, for Xray also geoip.dat and geosite.dat with the archive checked against its .dgst, a systemd or OpenRC service and an empty config if there was none. If curl and unzip are missing, the manager installs them.

#### Squid

The window edits squid.conf:

- ports, cache, DNS, timeouts and log. Sizes and times are written with units, for example 256 MB or 30 seconds: Squid reads a bare number as bytes or seconds.
- an upstream proxy that all requests go through (cache_peer with never_direct).
- caching on or off (cache deny all).
- http_access rules in order. A new rule goes before `http_access deny all`, and with Basic Auth on before the rule that lets the users in, as Squid reads no rule after it for them. Dragging keeps rules on their side of an `include`.
- acl lines.
- basic_ncsa_auth users. Their passwords are hashed on the host: `openssl passwd -apr1`, without openssl `cryptpw` from busybox.

A changed squid.conf goes through `squid -k parse` and comes back on an error. A running Squid takes it with `squid -k reconfigure`, and a new cache_dir restarts it. A port another program listens on is refused, and when Squid does not listen again with a new setting, the old file comes back.

Basic Auth of Users adds a rule that lets the users in before `deny all`. The Debian, Fedora and Alpine packages allow `localhost` above it, so from the host itself Squid still lets you in without a login. It also writes `authenticate_ttl 0 seconds`, so a removed user and an old password stop working at once: without it Squid 4 and later keeps letting in a user it knows. Connections already open go on until they close.

Squid also sums up its access log for 30 days, with rotated and compressed files, by clients and by sites: requests and bytes for a day, a week and a month.

#### tinyproxy

- Port, listen addresses and addresses of outgoing connections.
- Allowed and denied clients, ports for CONNECT, limits. A denied client stays out even when an allowed network takes it in.
- The Via and X-Tinyproxy headers, an upstream proxy.
- BasicAuth users. Their names and passwords may contain only Latin letters, digits, dots, hyphens and underscores, otherwise tinyproxy does not parse them.
- The last BasicAuth user goes only when Allow or Deny limits the clients: without users tinyproxy asks nobody for a password.

tinyproxy has no file check, so a running tinyproxy restarts after a change. If it is not up within 3 seconds, the previous file comes back.

#### shadowsocks-libev

The window edits the server from config.json: addresses, port, password, AEAD cipher, mode, timeout, plugin, TCP Fast Open, port reuse, no delay, IPv6 first and the DNS servers of ss-server. After a change the service restarts, and if it does not come up, the previous file comes back.

Client Link gives an ss:// link by SIP002 with a QR code. If the server listens on loopback or on all addresses, the link gets the address the session came to the host on.

The Debian package runs the server with DynamicUser, and config.json must be readable by everyone. So any user of the host sees the password in it.

#### Dante

Dante is called danted in Debian and Ubuntu and sockd in Fedora, Arch and Alpine. The window edits:

- the settings outside the rules: internal, external and the rotation of its addresses, SOCKS and client methods, the users it runs as, negotiation, connect and idle timeouts, the log.
- client and socks rules in the order Dante checks them. A new rule goes before the rule of its kind for any addresses.
- the users of the username method. These are system accounts without a shell, their passwords go to chpasswd. An SSH server that takes passwords still lets them open tunnels (`ssh -N -L`) into the network of the host: `DenyUsers` or `AllowGroups` in sshd_config shuts them out.

A changed file goes through `danted -V` or `sockd -V` and comes back on an error. The file from the packages does not set internal and does not pass the check until the address is set.

The username method checks the password against /etc/shadow, which only root reads. So with it the program sets `user.privileged: root`. Debian has proxy there, and with it the login fails. A new rule writes `error connect disconnect` to the log: without `log:` Dante writes nothing about the clients of the rule.

#### 3proxy

3proxy (the Fedora package):

- the settings before the rules: DNS and the size of its cache, the log and the number of its rotations, connections, timeouts, addresses.
- auth, allow, deny and flush lines together with the services they belong to, in the order of the file and with dragging. 3proxy reads them in order.
- the users of the users lines. A new password is written as crypt MD5 (CR). A file of users a line names, as `users $/etc/3proxy/passwd`, stays as it is, and its users are not shown.

3proxy has no file check, so a running 3proxy restarts after a change. If it does not come up, the previous file comes back.

#### sing-box and Xray

The window shows the inbounds (tag, kind, address, port, TLS or Reality, transport, users) and the users in tables.

- A new user gets a UUID or a password the host gives out.
- Client Link gives a link for VLESS, VMess, Trojan, Shadowsocks and Hysteria2 with a QR code. The program derives the public Reality key from the private one by itself.
- Edit config.json opens the whole config.json in the editor.

After a change `sing-box check -c` or `xray run -test -c` reads the new file in its place. If the check fails or the service does not come up, the file comes back.

**New server.** New on the Inbounds tab (or New Server on the Service tab) opens the server wizard with one of the schemes: VLESS + REALITY, Shadowsocks 2022, Trojan + TLS, VLESS + WS + TLS, for sing-box also Hysteria2 with salamander obfuscation.

- Certificate: signed by the program itself, files of the host, or ACME for sing-box. The links of a server with a self-signed certificate let a sing-box client skip the check and an Xray client pin it (pcs).
- Tag, port (443, then 8443, then a free one above 20000), the site Reality takes the handshake from (dl.google.com) and the name of the first user are already filled in.
- The core gives out the UUID, the program makes the Reality key itself, the short ID comes from /dev/urandom.

The file goes through the check, the service starts and is set to start at boot. If the service does not come up, the previous file comes back and the service stops. The links appear right after OK in the wizard. The wizard opens the port of the new server in ufw or firewalld if one of them keeps the rules, and Remove of the inbound closes it.

The shadowsocks inbound from the example of the sing-box package has a password published in the sing-box repository. The wizard removes such an inbound, Install Now removes it right after the install. While it is in the file, the sing-box service does not start, is not set to start at boot, and the file is not saved.

**Editing an inbound.** Client Links of an inbound gives the links of all its users with QR codes, Remove deletes the inbound. The form of an inbound edits all its settings: tag, port and address, transport (network, path, Host, gRPC service name), TLS or Reality (server names, ALPN, certificate files, target, short ID and private Reality key), sniffing for Xray, Shadowsocks cipher and key, for sing-box salamander and Hysteria2 speeds.

- A secret left empty after "+" is made again by the host.
- An inbound switched to Reality gets the key, short ID and site of the wizard. An inbound switched to TLS without a certificate gets a certificate signed by the program itself.
- An inbound switched from TCP to another transport takes the flow `xtls-rprx-vision` away from its users, as Vision works over TCP with TLS or Reality alone. Give the users their new links.
- A new tag or port moves the ufw or firewalld rule the app made for the inbound. A port the app did not open stays closed, and a ufw rule you narrowed to some addresses stays as it is.
- A user can be renamed and given another flow and secret.
- The first user of a Shadowsocks inbound that had one password shuts out the clients of that password, as the programs then take users alone. Give them new links.
- The last user of a SOCKS or HTTP inbound stays, and in sing-box also the last user of Shadowsocks: without users such an inbound would let clients in without one. Remove the inbound itself.

**Outbounds.** The tab shows the outbounds with their server, the outbound they go through, and which one is the default. New makes direct, block (for Xray) or an outbound to a server from a link. Such an outbound can go through another one, that is a chain. A new outbound goes after the others and does not become the default. Make Default puts an outbound first and for sing-box removes route.final. An outbound that a rule, a chain or the default points to is not deleted.

**Routing.** The tab keeps the rules in order, with dragging. Domains (with subdomains, or full:, keyword:, regexp:), geosite, geoip, addresses and inbounds go to an outbound or to block: the blackhole outbound for Xray and the reject action for sing-box. geosite and geoip for Xray are its files. sing-box has had no geosite of its own since 1.12, there these are the SagerNet rule sets. sing-box downloads them from GitHub and keeps them in its cache (`experimental.cache_file`), so it also starts while GitHub is out of reach. If it cannot download a new set, the app puts the old config back and shows the error. Block Ads adds a rule that blocks category-ads-all. Conditions the form does not have, for example ports, stay in the rule and are shown in Other Conditions.

**Clients.** The Clients tab of Xray and sing-box makes a client on this host from the link of a server: vless://, vmess://, trojan://, ss://, hy2:// (Xray without Hysteria 2). The client gets a separate file `/etc/networkhelm/<program>/<name>.json` and a separate service `<program>-client-<name>`, so a server of the same program on the host keeps its config. The client takes SOCKS on 127.0.0.1, sing-box also HTTP on the same port. The file goes through the check of the program, the service starts and is set to start at boot.

Xray 26.12.22 no longer reads the `vnext` and `servers` of outbounds, which the app wrote before. Start writes the file of such a client anew, and any change in the tables of Xray does it with the outbounds of `config.json`.

A sing-box client before 1.14.4 does not connect to REALITY servers on Xray 26: it does not send X25519MLKEM768. So for a REALITY link of an Xray server the Clients tab of sing-box refuses on these versions and offers an Xray client.

A file with the comments Xray allows is not JSON for the tables and is edited only in the editor.

Xray 26 from the release was tested on Debian 12 and Ubuntu 24.04: the requests of Xray clients made from their links went through VLESS + REALITY and Trojan + TLS servers created by the wizard.

#### System Proxy

System Proxy writes one proxy address with a login into several places:

- `/etc/environment`, which each new login gets and pacman takes the proxy from. On Alpine it is `/etc/profile.d/networkhelm-proxy.sh`, for a new login in a terminal and apk in it.
- its own apt file.
- `dnf.conf`.
- `/etc/sysconfig/proxy` for zypper.
- a drop-in for the Docker unit, after which Docker restarts.

The passwords lie in these files the way the programs expect them. The windows do not show them back, and an empty password field keeps the old one.

### Containers on a Linux host

If the host has `docker` or `podman`, the menu gets a Containers group. Its items open one Containers window with tabs in the order of the menu: Overview, Containers, Images, Volumes, Networks, Stacks, Pods for Podman, Registries, Monitor, System. On a host without an engine the group and the window have only Overview.

What Install Now or the packages window put on the host appears in the menu at once, and what was removed disappears, without a new connection. The engine tabs appear within five seconds after the installed engine starts to answer.

#### How the program reaches the engine

The program talks to the engine API through `docker system dial-stdio` (`podman system dial-stdio`) in a channel of the SSH session, like `docker -H ssh://`. Nothing is installed on the host, no ports are opened.

The program reaches the engine as the login user if the engine is open to that user. This is so for root, for a member of the `docker` group (this group equals root on the host) and for rootless Docker through `DOCKER_HOST` or a socket in `$XDG_RUNTIME_DIR`. If the engine answers "permission denied", the program goes through sudo, like the other windows of the host.

A login in the `docker` group gets root on the host through Docker. On the first connection where this shows, the program says so in a line above the windows, once for each host.

Podman:

- A login other than root gets the system Podman through sudo if there is `/run/podman/podman.sock`, otherwise its own Podman.
- If the socket of the login does not answer, the program starts `podman system service --time=900`, and the service ends by itself after 15 minutes without connections.
- The `docker` command from the podman-docker package counts as Podman.
- Podman 3 (Ubuntu 22.04) has no `dial-stdio`, the program cannot reach such a Podman.

#### Installing

Overview shows Docker, Podman and Compose with versions and packages under the names the distribution gives: docker.io in Debian and Ubuntu, moby-engine in Fedora, docker-ce and docker-compose-plugin from the Docker repository in RHEL and its relatives, docker-cli-compose in Alpine, podman-compose where only Podman is installed.

Install Now asks for confirmation, then installs the ticked rows with the package manager of the host and shows its output. Docker that was not there before starts at once and is set to start at boot: `systemctl enable --now docker`, on Alpine `rc-update` and `rc-service`.

- Where `docker` is the podman-docker script, the Docker row says so and offers no package: moby-engine conflicts with podman-docker.
- If only Compose v1 is installed (`docker-compose` 1.29.2 in Ubuntu and Debian 12), the Compose row offers v2, and v1 stands as a separate row without a package.

#### Containers

A container row starts with state letters, like the flags of RouterOS:

| Letter | State |
| --- | --- |
| R | running |
| P | paused |
| S | restarting |
| X | stopped |
| E | stopped with an error code, or dead |
| H | healthy |
| U | unhealthy |

Then come the name, the stack (Compose project), image, status, creation time, address, published ports, CPU and memory. The column menu adds the other columns. Commands: Start, Stop, Restart, Pause, Resume, Kill, Hang Up, Recreate with Pulled Image, Duplicate, Save as Image and Remove with Volumes.

The form of a container is split into tabs by the keys of `docker run`: General, Env, Ports, Mounts, Network, Resources, Restart, Healthcheck, Security, Logging and Runtime. Values are written as on the command line: `8080:80/tcp`, `src:dst:ro`, `512m`, `1m30s`. A line of Mounts left as it was keeps the options it does not show, such as the SELinux label of `:Z`.

- CPU, memory, pids and the restart policy change on the fly (`docker update`). A limit taken off needs the container made anew. A new name is a rename.
- Any other change recreates the container, and only with the Recreate field ticked. The old container is renamed, the new one is created and started, and only then the old one is removed. If a step fails, the new one is removed, and the old one gets its name back and starts again.
- With another image, by Recreate with Pulled Image too, the variables, the command and the labels the old image gave the container give way to those of the new one. What was set by hand stays.

Variables whose name has pass, secret, token, key, credential, private or auth in it go into the Secret Variables field. Their values are not read back, an empty value keeps the old one, and on the "Inspect" tab they are masked. With "Hide passwords and keys" on, each line of the field is shown as dots with an eye, like a password, and the change log also has dots instead of values.

The container window:

| Tab | What it has |
| --- | --- |
| Logs | follows the container. Text filter, the last 100, 500, 5000 lines or all, time. "Save" writes the shown lines to a file. stderr in another colour |
| Terminal | `exec` with a shell and a user, or `attach` |
| Stats | CPU in percent of one core, memory against the limit, network and disk per second over the last two minutes |
| Processes | `top` |
| Inspect | inspect |
| Changes | `diff` |
| Files | the list is read by `ls -la` inside the container. For an image without ls, for example distroless or scratch, the list is empty. Download and upload go through API archives |

Terminal in the row menu opens the shell of the container at once: bash if the image has it, otherwise sh. The Terminal tab of a window opened by another item first asks for the shell and the user. An empty shell means the same choice, bash or sh.

#### Images, Volumes and Networks

Images shows a row for each tag with ID, size, creation time and the number of containers that use it. Commands: Pull with the progress of each layer, Pull Again, Tag and Push, History, Inspect, remove and Remove Forced, Save to File and Load from File. The file stays on the host, the files window moves it to the computer.

Volumes shows the driver, the mount point, the number of containers that mount it and whether the volume is anonymous. A new volume is created with driver, options and labels. Browse shows the files of a volume through a helper container `alpine:latest` with the volume in `/volume`, without network. It is created only after you agree and is removed when the window closes, at the latest after an hour.

Networks: bridge, macvlan and ipvlan with subnet, gateway, range, IPv6, parent interface and mode, internal and attachable. A network shows its containers, and you can connect a container with an alias and an address and disconnect it. Docker does not take aliases on the default bridge, and the window says so before the request.

Prune of containers, images, volumes and networks first shows what will go and removes the ticked items one by one. An item the engine does not give up does not stop the others.

#### Stacks

Stacks shows the Compose projects found by the labels of their containers, and the folders `~/stacks/<name>` with a Compose file. The program calls `docker compose` or `podman compose`, without them `docker-compose` or `podman-compose`, in the folder of the stack and the same way as the engine (through sudo as root).

- Up, Down, Down with Volumes, Restart, Pull, Build.
- Services with their state and one log of all containers of the stack.
- Editing compose.yaml and .env. Compose first reads the stack with the draft (`config`), and only then the file is replaced.

A new stack goes into `~/stacks/<name>`: files from the window, a template or a clone of a Git repository. Compose reads it before the start, and a stack it could not read does not stay.

The program comes with ten templates: nginx, PostgreSQL, Redis, Home Assistant, AdGuard Home, Uptime Kuma, WordPress with MariaDB, Gitea, Grafana and Prometheus. The passwords in their .env are placeholders. "Save as Template" in the stack editor adds your own template.

#### Registries

Registries keeps the registry logins where the program keeps passwords (see [Where the data lives](#where-the-data-lives)). The login goes in the `X-Registry-Auth` header with each pull and push of its registry:

- from the Pull and Tag and Push windows.
- with the pull of Recreate with Pulled Image.
- with a pull that a new container or a recreate from the form needs when the host does not have the image.

The login does not stay on the host. Compose pulls the images of a stack only with the logins of the host itself. `docker login` on the host runs only from the "Log In on the Host" button, the password goes to its stdin.

#### Monitor, System and Pods

Monitor:

- "Engine": the engine and API version, system, kernel, storage driver, cgroup, processors and memory, containers by state, images, root folder, whether the engine is rootless, and the state of Swarm, which the program only shows. Below are the containers that take the most CPU and memory.
- "Events": what the engine kept for the last hour or day, then what happens now, with a filter by kind and by name, image or ID.
- "Disk" (`system df`): how much images, containers, volumes and build cache take and how much of it a prune would free.

System shows daemon.json and "Prune" of containers, images, volumes and networks. The prune does not touch the build cache.

Pods of Podman: status, containers, how many of them run, networks. Start, Stop, Restart, Pause, Resume, Kill and remove together with the containers.

#### Changes under the guard

The [guard](#change-guard) covers the changes that can cut the session:

- a macvlan or ipvlan network whose parent is the interface the session came through, or a VLAN on it.
- a bridge network whose subnet holds the address the session came from: the host would look for its own LAN behind the bridge.
- connecting a container to such a network from the network window.
- saving daemon.json.

The host puts the old state back in 60 seconds if the program cannot reach it after the change, and a second login checks that new sessions are still let in. A container that the form creates on such a network, that Duplicate copies or Recreate recreates goes without the guard. A rootless engine does not reach the interfaces of the host and does not need the guard.

daemon.json is first checked with `dockerd --validate --config-file`. Then it is written, Docker restarts (`systemctl restart docker`, on Alpine `rc-service docker restart`), and the program waits up to 30 seconds for `docker info`. The containers stop with Docker, and only those with a restart policy start again. If a step fails or the session is lost, the previous file comes back, and Docker restarts again.

Podman has no daemon.json, and rootless Docker keeps its own in `~/.config/docker` of the login and restarts with `systemctl --user restart docker`. The tab edits only the file of the system Docker and says so in both cases.

#### Tested

I tested in LXC containers with Arch Linux (Docker 29.9.3, Compose 5.7.1) and Fedora 44 (Podman 5.8.9, podman-compose 1.6.0). Containers were created from the form, edited, recreated and removed. A stack of two services was brought up, edited and brought down. Pods, a volume through the helper container, networks with aliases and daemon.json under the guard (12.8 seconds together with the Docker restart) were tested.

Not tested on a real host: push to a registry, pull from a private registry with a saved login, rootless Docker, Podman for a login other than root, and macvlan on the interface of the session.

### Other devices

Pick "Other device: SNMP, UPnP". For Linux SSH will do, see [Linux over SSH](#linux-over-ssh). UPnP and TR-064 find a device by port 1900 (a FRITZ!Box has its description on port 49000) and work read-only.

#### MikroTik SwOS

Choose MikroTik SwOS and enter the switch IPv4 address. Open SwOS in browser takes you to the switch over HTTP. Sign in there separately. The app does not pass the community to the browser.

For monitoring, enable SNMP on the switch. Enter the community and connect over UDP 161. Ports shows link state, rates and counters. Hosts lists learned MAC addresses and opens client details. If the switch omits the interface mapping, only the bridge port number is shown. System shows switch details. SNMP writes are disabled. Try `swos.demo` without hardware.

#### SNMP

For SNMP v2c put the community into the "Community" field. Its text is not hidden, the default is `public`, there is no user field. SNMP v3 needs a user name and passwords.

The program reads interfaces, addresses, routes, ARP, neighbors and storage into separate windows of the main menu.

Once the main menu is there, the program walks the agent the way `snmpwalk` does: the mib-2 (1.3.6.1.2.1), enterprises (1.3.6.1.4.1) and SNMP modules (1.3.6.1.6.3) trees. The walk takes no more than 12 seconds and 20000 objects. It reads 20 rows from each column and 500 objects from each unknown subtree. The windows read the rest when you open them. While the walk runs, the windows of the main menu already work.

When the walk is done, the menu gets the "MIB" group with a window for each MIB module (IF-MIB, Q-BRIDGE-MIB, POWER-ETHERNET-MIB and so on). The window has a tab for each table and a form for each group of single values. What the main menu already has (interfaces, addresses, routes, ARP, storage, system name) is not repeated there. A window of the "MIB" group reads no more than 1000 rows of a table and refreshes once every 10 seconds.

Names, types and value lists come from a built-in dictionary of 30 standard modules and net-snmp modules. Values are shown the way a person reads them: states as words, time as a duration, MAC and IP addresses as addresses, "yes" and "no".

A subtree the dictionary does not know, for example the vendor's own objects under enterprises, is shown in a window with the name of the vendor (MikroTik, Cisco, Huawei and others). It has a row per object: the OID inside the subtree, type and value, no more than 2000 rows.

#### Writing over SNMP

Writing needs a community or a user with write access.

- You can change any column the dictionary marks as read-write or read-create. All changes of one row go in one request, and the agent applies all of it or nothing.
- The value of an unknown OID is changed in the type the agent reported. Counters are never written.
- Rows are added and removed in tables with a RowStatus column: VLANs from Q-BRIDGE-MIB, SNMP targets, communities, VACM views. A new row first gets its index, for a table numbered by one number the window offers the next free number. The program sends createAndGo, and to an agent that builds a row step by step createAndWait, the values and active. A row the agent did not take the program removes again.
- In tables without RowStatus rows are removed only where the standard defines a value for it, for example `invalid` of dot1dStaticStatus.
- SNMP tables have no row order, so rows are not moved.

**SNMP has no rollback like Safe Mode.** A wrong change of the VACM, USM or community tables can lock the program out of the agent.

## Safety

The program keeps the fingerprints of accepted certificates and SSH keys. If a router has changed its certificate or key, the program tells you. Protocols without encryption are marked in the connection window and in the main window.

"Settings" has two items:

- "Hide passwords and keys": in tables, dialogs and the change log they are dots, the eye in the field shows the value.
- "Ask before removing from the router".

### Safe Mode

Safe Mode protects against a change after which the router stops answering: if the connection drops, the router puts the old settings back by itself. How it works depends on the router.

**RouterOS.** Press Safe Mode in the top bar. While it is on, the router puts the old settings back by itself if the connection is lost. The button turns into a menu with a change counter: "Keep changes" keeps them, "Roll back changes" undoes them. If you close the connection without a choice, the program asks whether to keep the changes.

**VyOS.** The button turns on commit-confirm for each change. If the program loses the connection after a change, VyOS reboots in about a minute with the configuration saved before it.

**OpenWrt, OPNsense and pfSense.** Instead of Safe Mode the bar has an "Apply" button, it applies the changes made.

- OpenWrt runs `uci apply` with a 90-second rollback timer. If the address changes, open a new tab in the same running app and connect to the new address with the same login and protocol. Once the app recognizes the rpcd session, open the "Apply" shield menu and choose "Keep changes". The timer starts with the first apply. If the menu does not appear, wait for the rollback.
- OPNsense 24.7 rolls back firewall rules. The API of version 26.7 has no rollback.
- pfSense has no rollback at all.

Where there is no way to roll back, the program says so.

**Linux.** Firewall, VPN and Docker network changes are protected by the [guard](#change-guard): if the connection is lost after a change, the host puts the old state back in a minute.

## In a browser

A browser cannot open connections to routers by itself, so a gateway stands between it and the router. The gateway keeps the saved routers and their passwords and connects to the routers in place of the page.

The page has the terminal of the app: the console of a router and the shell of a Linux host or a container. It is drawn by xterm.js, which the page loads with the first console. Ctrl+C copies a selection and Ctrl+V pastes, as in the console of Windows, and the mouse wheel scrolls back through the output.

### From the desktop app

1. Open "Settings", "Access from a browser...".
2. Set a password (the login is `admin`), pick a port and press "Open the access". The window shows the addresses of the computer and the certificate fingerprint, and a QR code for a phone.
3. Open the address in the browser of a phone or another computer on the same network.
4. The browser warns once about the self-signed certificate. Compare its SHA-256 fingerprint with the one in the window and go on.

While the access is open, the port is shown in the title of the window. On the next start the app opens the access again.

The "Any address, not only the local networks" checkbox is for access from outside the home network, through a forwarded port or a VPN. The gateway then asks for a code from an authenticator app (Google Authenticator, Aegis, 2FAS and the like) every time.

### As a separate gateway

The gateway archive (`NetworkHelm-gateway-<version>-windows-x64.zip` or `-linux-x64.tar.gz`) is unpacked and run without installing Java: `networkhelm-gateway.bat` on Windows, `./networkhelm-gateway.sh` on Linux. Then open `https://<computer address>:8443`.

- The password of the first start is shown once in the console window or in the log. If you lost it, set a new one with `--reset-password`.
- The gateway also runs as a jar, it needs Java 17 or later: `java -jar NetworkHelm-gateway-<version>.jar`. The address of the Docker image, if one is released, is in the release notes.
- By default the gateway answers only local networks. `--public` opens it to any address and makes the code mandatory, `--code` turns the code on for the local network too.

More about the gateway (all options, Docker, a container on a RouterOS router, a systemd service) is in [server/README.md](server/README.md).

### Directly on an OpenWrt router

A router with LuCI can serve the page itself and reach only itself through `/ubus`. Such a page has no terminal and no files. How to set it up is in [server/README.md](server/README.md#directly-on-an-openwrt-router).

### Demo page

Open `routeros.demo` and choose New Terminal. This local console reads the same sample data as the tables. Try `/interface print`, `/ip address print` or `/ip firewall connection print count-only`. Enter `?` for the full list. The console cannot change settings or contact a router.

https://networkhelm.vasmarfas.com/ shows the interface on made-up routers and a made-up Linux host. It has no gateway, and a page in a browser can do only HTTP, so it cannot reach most real routers.

RouterOS does not help here. Its REST API sends no CORS headers and answers a preflight request with 503 (the MikroTik page about the REST API says so), so the page cannot call it even over HTTPS with a trusted certificate. Direct Sockets in Chrome would give a page real TCP, but they are open only to isolated contexts like installed Isolated Web Apps, not to ordinary pages.

How such a page works and what it can do is in [app/webApp/README.md](app/webApp/README.md).

## Network tools

The "Network tools" button in the connection window and the wrench in the top bar of a router open a set of tools. They run on the computer or phone itself.

| Tool | Computer | Android | iOS | Browser |
| --- | --- | --- | --- | --- |
| Ping, Traceroute | yes | yes | yes | no |
| Port scanner, LAN scanner, DNS lookup | yes | yes | yes | no |
| Whois | yes | yes | port 43 only | no |
| IP info, Speed test | yes | yes | no | no |
| Wake-on-LAN | yes | yes | yes | no |
| Subnet calculator, Subnet splitter, Transfer time, Port reference | yes | yes | yes | yes |
| WiFi channels, WiFi by country, MAC vendor lookup, IP and HEX, Password generator | yes | yes | yes | yes |

A browser does not open sockets, so on the page only the tools without network work. The others stay in the list marked "only in the app".

RDAP in Whois, IP info and the speed test send requests to third-party hosts, which are listed in a line under their form. They need HTTPS with the certificate checked by the system, and that is there on a computer and on Android. On iOS of these three only Whois over port 43 works.

The scanners send many packets. Run them only on networks you manage.

**Ping.** Echo requests through the system `ping`. On Android it is `/system/bin/ping`, no root needed, on iOS an ICMP socket that needs no rights. The second way measures the time to set up a TCP connection to a port, 443 by default.

- You set the count or "Until stopped", interval, timeout, packet size, TTL, the "Don't fragment" flag and a forced choice of IPv4 or IPv6.
- It shows the address the name resolved to, a chart of the last 100 response times (a lost response is drawn as a red bar) and the last 20 responses.
- Totals: sent, received, lost in percent, minimum, average, maximum and jitter, that is how far the times stray from the average.
- "Find path MTU" sends echoes of different sizes with the "Don't fragment" flag and finds the largest packet that gets through. IPv4 only, from 576 to 1500 bytes.

**Traceroute.** The same `ping` with TTL from 1 to 30. Each hop has an address, a name and a time. The name comes from a reverse lookup through the system resolver: it runs after the hop is shown, waits no more than 2.5 s and is turned off with a checkbox. The trace stops at the target or after eight silent hops in a row.

**Port scanner.** TCP connections to a list or range of ports of one host (`22,80,443`, `1-1024`), by default 64 at once and 800 ms for each. A port that did not connect is shown as closed or filtered. Open ports are named from the port reference.

**LAN scanner.** Checks a range: `192.168.1.0/24`, `192.168.1.10-100`, `192.168.1.10-192.168.1.99` or an address with a mask, no more than 4096 addresses. The network address and the broadcast of a subnet are not checked. The scanner starts with the /24 of this device, and if there are several networks, it offers a list.

Each address gets an echo request (48 addresses at once) and TCP connections to ports 22, 53, 80, 139, 443, 445, 5000, 8080, 8291 and 62078. A host that answered anything goes into the list with name, MAC address, vendor, response time and open ports. MAC addresses come from the ARP table of this device. A host that is in the table but answered none of the checks is shown too.

iOS and Android 10 and later close the ARP table to apps. There the list has no MAC address and vendor columns, and hosts that answer only ARP are not found.

**DNS lookup.** A, AAAA, MX, NS, TXT, CNAME, PTR, SOA, SRV and CAA over UDP at Cloudflare, Google, Quad9, Yandex or a server you type in. A truncated answer is asked again over TCP. An IP address is looked up as PTR.

**Whois.** Two tabs.

- RDAP asks the registry over HTTPS about a domain, an IP address, a network in CIDR notation or an AS number. It shows status, dates, DNS servers, registrar and the contacts the registry discloses as lines. The raw JSON is turned on with one checkbox. The server comes from the IANA files on data.iana.org, and if they do not have it, rdap.org is asked.
- Port 43 asks whois.iana.org, follows its referral to the registry and, if the registry names a registrar, to the registrar. A server that refused leaves on screen what it managed to send and is named under the text.

**IP info.** Type an address or a host name, an empty field means your public address. The tool shows:

- the addresses the name resolves to, and the reverse name.
- AS, prefix, country and registry from the DNS service of Team Cymru.
- the network record from RDAP with an abuse contact.
- location and provider from ipwho.is, and if it did not answer, from ipapi.co.
- for your own address also the address of the other family from ipify.

Each block names the host it asked. A failure of one block does not stop the others.

**Speed test.** Latency (median and jitter over five requests), download and upload over four parallel connections to speed.cloudflare.com or another server with the same `/meta`, `/__down` and `/__up`. The first half second of a phase is not counted, the next 8 s are, and the number on screen changes as it goes. "Stop" cuts the connections.

**Wake-on-LAN.** Sends a magic packet to a MAC address by broadcast UDP, by default to 255.255.255.255, port 9.

**Subnet calculator.** For IPv4 it shows the network, mask, wildcard, broadcast, first and last host, number of hosts, class and the binary form. For IPv6 it shows the network, the first and last address and their number. A range (`192.168.1.10-192.168.5.110` or `192.168.1.10-100`, where the number is the last octet) gives the first and last address, their number, the smallest set of CIDR blocks that covers the range exactly and the smallest network around it.

**Subnet splitter.** Three modes.

- "Equal" splits a network (or a range that is exactly one network) into parts by their number or by prefix. The number of parts is rounded up to a power of two, the table holds up to 1024 parts.
- VLSM gives each host count its own block, from the largest to the smallest, inside a network or a range. A block is not smaller than /30.
- "Summarize" merges a list of networks and ranges, one per line or separated by commas, into the smallest set of CIDR blocks.

**Transfer time.** From two of three values (size, speed, time) it computes the third. Sizes from B to TiB, decimal and binary, speeds from bit/s to GB/s, time in hours, minutes and seconds. Overhead in percent is the share of the speed that carries no data. For a known size the result also shows the time at 10 Mbit/s, 100 Mbit/s and 1 Gbit/s.

**Port reference.** 109 well-known TCP and UDP ports with protocol, service and a short description in the language of the interface. The filter takes the start of a number, part of a service name, a protocol or a word from the description.

**WiFi channels.** The channels of the 2.4, 5 and 6 GHz bands with frequencies. The band and the width are picked with buttons. For 2.4 GHz at 40 MHz you also pick where the second half of the channel goes: above (Ce) or below (eC). For 5 and 6 GHz the 40, 80 and 160 MHz blocks are shown. "Show the chart" draws the channels on a MHz axis and marks non-overlapping channels, DFS (the router checks for radar before it starts), PSC, the chosen channel and the channels it touches. A click on a channel in the chart or in the table shows what it touches.

The frequency field in the wireless, wifi and CAPsMAN windows of RouterOS has a button with a radio icon and the "Channels" hint, it opens the same list. For a wireless interface the list is checked against the channels the router allows. An unavailable channel says with which width it would fit, for example "fits with 20/40mhz-eC".

**WiFi by country.** Which frequencies, widths and power a country allows. The "Country" view shows the rules of one country, the "Where allowed" view finds the countries where the needed channel, width and power not below the given one are allowed. The rules come from wireless-regdb, the Linux kernel and OpenWrt work by them. RouterOS has its own rules: open the tools from the window of a router with the wireless or wifi package and pick the router itself as the source. The wifi package needs a radio, without one the window says so. The radio and its license may allow less than the rules of the country.

**MAC vendor lookup.** Looks up the vendor in the built-in IEEE registry (58623 blocks as of 2026-09-25), the longest prefix wins. A MAC address with the "locally administered" bit, which phones use to hide the device, has no vendor and is marked "random or local".

**IP and HEX.** Turns IPv4 addresses into the value of a DHCP option in hex, the way RouterOS takes it: `10.103.0.250` gives `0x0A6700FA`. With a sub-option code it adds the code and the length, as option 43 needs: with code `1` you get `0x01040A6700FA`. A hex value is read back: addresses, sub-options as code-length-value, and text.

**Password generator.** A password of 4 to 128 characters, 16 by default, of lowercase and uppercase Latin letters, digits and the characters `!#%&*+-.:=@^_~`. It has no `$`, `?`, `"`, `'`, backtick, `\`, `;`, `[`, `]`, `{`, `}` and no space: the RouterOS console and scripts read them in their own way. The strength in bits is shown under the password. "Another" makes a new password, "Copy" puts it on the clipboard.

## Charts

Any number of a table or a form can be drawn over time.

Use the line menu to show sample points, switch to a stepped line or set an upper limit. Clear the field to remove the limit. The chart template saves these settings. Hover over the chart to read the values at a specific time.

- "Chart" in the menu of a number cell of a table (the right mouse button on the cell) opens a panel of charts with the values of the selected rows. The chart button beside a number of a form does the same for that field, on a touch screen too.
- While a panel is open, "Add to <panel>" puts the value onto it as a new chart, and "Add to the chart <chart>" onto a chart it has. A panel takes the values of any router whose tab is open.
- The "Charts" button in the toolbar of the router window opens an empty panel. On a phone a panel opens with the chart button of a form.

A panel draws its charts in a grid or one under another. All charts of a panel share the time scale and the pointer. A chart has a scale for each unit of its lines, the first two written on the left and on the right. A line moves to another chart or to a new one by dragging its name or from its menu, and a chart goes to a window of its own and back.

The values are read once a second, the list on the panel sets 1 to 60 seconds. One request per table and round reads all lines of that table, and at one second RouterOS sends its counters by subscription. A counter, such as the bytes of an interface, is drawn as its change per second by the time of the answers of the router. A counter that goes down is taken as reset and leaves a gap. "Total" in the menu of the line draws the counter itself. A line keeps up to 200 000 points.

"Pause" stops the view, the recording goes on. The view shows 1 min, 10 min, 1 h or everything, the buttons zoom in and out. "Mark" puts a text on the time scale, for example where a change was made.

"Save as template" in "Templates" keeps the lines of the panel by table, field and row name, and "Open <template>" opens the same values on any router. "Export" saves the panel as a picture (PNG), a table (CSV) or data (JSON). The line of a disconnected router stands still, and on a router without the row of a template the line says "The router has no <row>".

## Grouping a table

Open the table tools and select "Group by field". For example, group Connections by protocol or DHCP leases by server. Pick "No grouping" to restore the original order before moving rules. Custom groups appear when the table finishes loading. Saving a view keeps the selected field.

In RouterOS Interfaces, sort by name with grouping off to see VLANs under their parent interface. Filtering out the parent keeps matching VLANs visible. To delete an IPIP tunnel, select it and click "Remove". This button is disabled for physical ports.

## Copying rows as commands

In IP Scan, right-click a result or hold a row on a phone to copy a cell or a row. To copy all results in display order, click a row and press Ctrl+A followed by Ctrl+C.

The menu of the right mouse button on the selected rows of a table copies them in several ways:

- "Copy as command" gives the commands that make each row again on this device: the console command on RouterOS, `uci` lines with `uci commit` on OpenWrt, `set` lines on VyOS, commands of ip, ufw, firewall-cmd, nft, iptables or the package manager on a Linux host, a `curl` request to the API on OPNsense and pfSense, lines of the CLI with `system configuration save` or a `curl` request to RCI on Keenetic. Ctrl+C and the copy button of the toolbar do the same.
- "Copy as script" adds what makes the commands a script: the path of the menu on RouterOS, `#!/bin/sh` and `reload_config` on OpenWrt, `configure`, `commit`, `save` and `exit` on VyOS, `#!/bin/sh` and `set -e` on the others, with the step that applies the change where the device has one.
- "Copy as text" copies the rows with tabs between the cells, Ctrl+Shift+C does the same. "Copy as CSV" and "Copy as JSON" give the rows in those formats, "Copy cell" the cell under the pointer.

A command carries only the fields a row has: not empty, not the default and not read-only. Dynamic rows are left out. The `curl` requests take the key from the environment: `OPNSENSE_KEY` and `OPNSENSE_SECRET`, `PFSENSE_API_KEY`, `KEENETIC_TOKEN`.

## Appearance

### Themes

The settings include four built-in themes.

| Theme | What it is |
| --- | --- |
| Modern | the default. Flat controls and the layout of WinBox 4 |
| Legacy | follows WinBox 3: raised buttons, tabs in a frame. It stays light until dark is picked in "Look" |
| Material | made after Material Design 3: pill buttons, rounded windows with a thin border, a tonal highlight of the current item, the title of the active window in a shade of the accent. Table rows are 26 dp against 24 in Modern, fields and window titles 32 dp |
| EVA | angled tabs, high contrast borders and chart grids. The chat includes MAGI mode for three profiles |

"Look" picks light, dark or "As the system". Modern and Material follow the system until the look is changed.

"Colour" picks one of eight accents, and Material builds both the light and the dark palette from it. On Android 12 and later "System colours" takes the palette Android builds from the wallpaper instead.

"Edit theme" opens the editor of the current theme. The built-in theme does not change: your own copy is saved with a name like "Modern, mine". The editor sets the name, the light and dark palettes, sizes, the font (the built-in Inter or the system one) and its size, the icons of menus and lists (no icon, a colour by place or your own picture) and the style of controls, classic or Material. The preview shows the result before saving. "Export theme" saves the theme to a `<name>.json` file, "Import theme" loads such a file, "Delete theme" removes your own theme.

### Sizes

The sizes are made for a mouse. On a touch screen, that is on a phone, a tablet or a foldable, any theme grows to 48 dp for a finger. In a narrow window with a mouse the controls grow to 40 dp. "Table rows" in the same settings add up to 8 dp to each table row or take 2 away.

The "Density" list in the same settings changes the table rows, menus, fields, window titles and toolbars of any theme. "Compact" makes them 4 dp lower, but not lower than a line of text, puts the fields of a form closer and makes the controls of a touch screen 40 dp, "Spacious" 4 dp higher, with 56 dp on a touch screen and 48 dp in a narrow window with a mouse. "Automatic" gives a phone, that is a touch screen narrower than 600 dp or lower than 480 dp, the 40 dp controls of "Compact" with the rows of "Normal", and elsewhere it is "Normal".

### Table tools

Open the three dots next to the search field in a list window.

- "Saved views" keeps the search, filters, columns, widths, sort order and grouping on this device. The view applies to the same table on other routers. Filters are plain text. If a filter field is missing, the current view stays in place.
- "Table changes" keeps one snapshot in the open table. Wait for a complete read and click "Freeze". Click "Compare" after the next update. This compares the rows received from the router before local filters, matching on row ID. A new ID counts as a new record. Only known fields participate. Timers, counters and credentials stay out.
- "Load times" shows the first rows and the full response separately. The copied report contains the app version, available protocol name, timings and counts. Times are measured on the client.
- On RouterOS, select a single DHCP lease, ARP entry, bridge host or wireless registration and open "Client details". It uses the MAC address first, then the IP address if there is no MAC. Cached results show their age. Click "Read again" to refresh or click a row to open the corresponding list with a filter.
- "Where used" checks Bridge Ports, VLAN, Interface Lists, IP Addresses, DHCP Server and DHCP Client. An unavailable section may contain more references. Scripts and other fields are outside this check. Opening this tool from a removal prompt cancels the removal.

### Tables and menus

"Comments in tables" puts the comment of a row above it, in a column, or removes it completely in all tables. The comments button in a table window sets a mode of its own for this table and stays highlighted while it has one. The "As in the settings" item at the top of its menu returns the table to the common setting, and a change of the setting returns all tables to it.

A settings window opens its tables with buttons, as in WinBox. For example, Static, Cache, Adlist and Forwarders in IP › DNS open one "DNS" window with a tab for each table, and the next button switches that window to its tab. The "Open the tables of a settings window as its tabs" setting puts them as tabs of the settings window itself, and the window grows to the height of the whole form. SNMP, NTP, UPnP, NAT-PMP, RoMON and Accounting in RouterOS 6 work the same way. Windows opened before the switch stay as they were.

A group of the left menu opens as a panel to the side of the menu. "Open the groups of the left menu downward" shows its windows as a list under the name, like the Keenetic web interface, and makes the menu 40 dp wider so the names fit. In a narrow window the list is always under the name.

The "One more such window" button in the title of a table or tool window opens a copy of the window with fields of its own: a second Ping goes to another address while the first one runs. The copies are saved with the layout of the windows and come back after a reconnect.

The "Menu and windows as in WinBox" setting is described in the section about [MikroTik](#menu-and-windows-as-in-winbox).

### Foldable devices

On a foldable device the program takes the fold into account.

- If you half open the device and stand it on a table, the windows stay above the fold, and the toolbar and the menu lie below it, at hand. On a phone the window title with the "Back" button goes down as well.
- If you hold the device like a book, the menu goes up to the fold, and the windows stand past it. When an open "Connections" panel leaves the menu less than its width before the fold, the layout stays the usual one.

A window keeps what it had, the typed text and the tab, when the device is folded and the layout changes from wide to phone. A window that does not fit on the screen after a rotation or a fold moves inside and shrinks. When there is room again, the window goes back to its old place and size, if it was not moved or resized meanwhile. The on-screen keyboard does not shrink a window: the area scrolls to the field you type into.

### Drawing without the graphics card

Windows, macOS and Linux select a renderer automatically. For graphics driver issues, turn on "Software rendering (CPU)" near the theme selector in Settings and restart the app. Turn it off and restart to restore automatic selection. Software rendering can reduce memory use and slow down scrolling in wide tables. Specifying a renderer at startup hides this setting. Legacy builds use compatibility mode.

### Tabs of other routers

The "Tabs of other routers" setting decides what a router tab that is not in front does:

- "Keep within the memory", the default. Each tab stays open, its windows go on reading the router, and coming back to the tab shows the windows at once. While the program takes more than the limit, the tab left first is dropped first. The Java heap counts on a computer and Android, the process memory on iOS. The limit is set in the "Memory of the program" field, the automatic limit is three fifths of what the platform gives the program.
- "Keep reading": all tabs stay open with any memory.
- "Drop, read again on return": the way it was before 1.5. A tab not in front stops reading and reads its windows again on return.

An open tab costs traffic, load on its router and memory. A browser does not measure memory, and all tabs are kept there.

The transfers of the "Files" window and a terminal session belong to the connection, not to the window. A window that is minimized or covered by others does not stop them. A closed "Files" window lets the transfers go on, and opened again it shows their queue. Only disconnecting from the router stops them.

The windows of Docker, the proxies and the VPN servers of a Linux host keep what was typed into them while they are minimized, and what they run goes on: a pull, a push, a new stack, a new VPN server. Closing the window stops a pull and a push, a change of the host goes on to its end.

On a computer a tab can leave the main window for a window of its own on the same connection: drag it off the strip of tabs, or pick "Open in a separate window" in the menu of the right mouse button on it. While the button is held, the tab follows the mouse in a small window of its own and goes back into the strip if you bring it back there. Dragged along the strip, a tab takes a new place among the other tabs. "Return to the main window" in the same menu of that window, closing that window or dragging its tab back onto the main window puts the tab at the end of the strip. On each move the windows of the router are drawn anew at their places: a running Ping stops, and a form loses what was typed and not applied. The settings, the search and the other dialogs open in the main window.

### Language of messages

The program writes its own messages in the language of the interface: with an English interface an error of the connection, of a field check or of a window refusal is in English. Text the router sent is shown as it is.

## Terminal clipboard

On desktop, drag to select text. Ctrl+Shift+C or Ctrl+Insert copies it. Ctrl+Shift+V or Shift+Insert pastes. On macOS use Command+C and Command+V. To copy on selection, turn on "Copy selected terminal text to the clipboard" in settings. By default, selecting text leaves the clipboard unchanged.

On Windows, Linux and macOS, a wrapped command copies as a single line. Resizing the window reflows shell output and keeps explicit line breaks.

If a remote program such as mc requests mouse events, it receives the wheel input. Hold Shift to select text. To scroll through shell history, use Shift with the wheel or press Shift+PageUp and Shift+PageDown.

## Terminal snippets

A snippet is prepared text the program types into the console of a router. Snippets are shared by all routers and go to your other devices with synchronisation.

### Snippet panel and menu

The bar above the terminal has a "Snippets" menu and a button that shows the snippet panel next to the console.

- In the panel the snippets lie in a tree of folders, with a filter field above it.
- A double click on a snippet or Enter on the selected one types it into this console. A click on a folder opens or closes it.
- The menu of the panel moves it to the left or right, dragging its edge changes the width. The side, the width and whether the panel is shown are kept on this device.

The "Snippets" menu shows the same tree: each folder stands under the one it lies in, snippets indented under their folder.

### Snippets from the connections panel

On the "Snippets" tab of the "Connections" panel in the window of a router a double click on a snippet opens a new terminal of the router of the current tab. The snippet is typed when the console shows its prompt. A router that first asks for a new password gets nothing until that question is answered.

With "Into every open terminal" ticked, a double click types the snippet at once into every terminal open in the tabs of all routers. The "Edit snippets..." item in the menu of the panel opens the library.

### Library

"Edit snippets..." in any of the menus opens the library: snippets and their folders as a tree. Nothing is saved until OK in the library.

- "New snippet" opens the editor of one snippet with a name, a folder, the text and the "Keys" checkbox. A double click on a snippet or the "Edit" button opens the selected one there.
- The button next to the folder picks one of the folders, a typed path creates a new one.
- "New folder" asks for a path like `AAA/cao`. A folder lives while there is a snippet in it.
- "Rename folder" changes the path of all snippets of the folder and the folders nested in it.
- With the mouse you can drag a snippet onto a folder, and it moves there, or onto another snippet, and it goes before that one.
- The arrows move the selected snippet up and down among the snippets of its folder. "Move to folder" takes it to another folder. On a touch screen this is the way to rearrange snippets.
- "Remove" removes the selected snippet, and a folder with its snippets after a question.

### Keys in the text

A line break in the text of a snippet means Enter. With the "Keys" checkbox, which a new snippet has ticked, these sequences work in the text:

| Sequence | What it types |
| --- | --- |
| `\r` | Enter |
| `\n` | line feed |
| `\t` | Tab |
| `\e` | Escape |
| `\b` | Backspace |
| `\\` | a backslash |
| `\p` | a pause of one second with nothing typed |

Without the checkbox a backslash stays in the text, as in a snippet of an older version. For example, `start shell user root\r\p\npasswd_temp\r` types a command, waits a second and types the password.

A device with a version before 1.5 moves snippets out of folders back to the top. Update the program on all devices before you put snippets into folders.

## When something does not work

| What you see | What is wrong | What to do |
| --- | --- | --- |
| "... does not accept connections on port N: the service is off or the port is closed" | the service on the router is off or the port is closed by the firewall | turn the service on (on RouterOS, for example, `/ip service enable api`) or pick another protocol. Ports that did not answer are grey in the list |
| "... does not answer" | a wrong address, no route, or a firewall silently drops the packets | check the address, ping the router, make sure you are on the same network. If the router is behind another router, use the "Via (ProxyJump)" field |
| "... cannot be found" | the name does not resolve to an address | type the IP address |
| "The login was refused: ..." | a wrong login or password, or the user has no rights to this service | check them and, on RouterOS, the group of the user |
| "... and NetworkHelm could not agree on TLS ..." | API-SSL is on in RouterOS, but the service has no certificate | pick "API (8728)", connect and issue a certificate in the "Prepare router" window |
| "No SNMP answer from ..." | the community is wrong or has no read access (a switch counts such a request as "illegal operation for community name supplied"), the agent is off or UDP 161 is closed | check the community on the agent: it must exist with read access and let your address in. SNMP v2c must be on |
| "the SNMP agent answered notWritable for ..." (or noAccess, readOnly, authorizationError) | the object is read-only on this agent, or the community or user has no right to write it | take a community or user with write access and a view that includes the object |
| "the SNMP agent answered inconsistentValue for ..." (or wrongValue, wrongLength, noCreation) | the agent does not take this value or this row: a required column of a new row is empty, the index is taken, the value is out of range | fill in the other columns of the row, take another index, check the allowed values in the documentation of the device |
| "Android does not let NetworkHelm reach the local network" | the permission is not granted | allow "Nearby devices" in the settings of the app in Android |
| "The connection was lost after sending the command. ..." | the connection dropped during a change | check the router first: the command may have run, and a repeat would run it twice |
| "The connection is lost, reconnecting..." | the connection dropped or the router rebooted. On a phone the system also closes the connections of an app in the background | wait: the session comes back by itself, open forms keep what you typed. On a phone this takes a few seconds after you return to the app |
| "Loading... 2187 of 34998" at the bottom of a list | over TCP 8291, SSH and REST a table of more than 2000 rows comes in portions, so the router does not have to hold it in memory whole. On a local network 30000 rows take about 10 seconds over REST and 40 over TCP 8291 | wait: the list is ready when the counter turns into the number of rows |
| A weak router (MIPS, for example hAP lite or RB951) is busy for several minutes after the first login | the program reads the window descriptions of this RouterOS version through the console once | wait until the first login is over or turn on "Menu and windows as in WinBox", see [below](#weak-router-after-the-first-login) |
| "Not loaded" and a "Retry" button under a list | the rows did not come, the reason is written next to the button | press "Retry" or F5 |
| The router stopped answering right after you typed the address | its password guessing protection took the port check for a login attempt | wait until the block is over and turn the check off in "Settings" |
| "The browser blocked the request ..." | a page in a browser can do only HTTP, and RouterOS sends no CORS headers | open the app through the gateway or connect with the app |
| The program does not start | on a computer the reason is written to the `NetworkHelm-startup-error.log` file in the temporary folder | take the file (`%TEMP%` on Windows, `/tmp` on Linux) and attach it to your report together with the version of the system |
| A window closes after an error message | the error is written to the `NetworkHelm-error.log` file in the same temporary folder, the full path is in the message | attach this file to your report |

Anything else you can ask in the [issue tracker](https://github.com/vasmarfas/networkhelm/issues). Do not paste addresses, passwords and keys into reports.

### Weak router after the first login

On the first login to a RouterOS version the program reads the window descriptions of this version through the console of the router, in the background behind the menu, and keeps them for the next logins. After each answer it rests four times as long as the answer took, so the walk takes no more than a fifth of the console. On a MIPS router this is several minutes. Over the API without TCP 8291 the schemas of all menu windows are then asked the same way, and the menu shows "Warming windows".

What you can do:

- wait until the first login is over. The next logins do not repeat it.
- turn on "Menu and windows as in WinBox". Then over TCP 8291 only the descriptions are read, in a few seconds.

Over TCP 8291 the interface speeds and the resource bar come from the windows of the WinBox port, which costs the router much less than the console.

## Where the data lives

The program keeps saved routers, settings and table layouts in its data folder. For the portable version for Windows it is the `NetworkHelm data` folder next to `NetworkHelm.exe`. The cache of menu descriptions and the info about routers the program has already logged in to over TCP 8291 are kept there too: with them the next login is faster.

Passwords and keys you asked to remember lie in the protected storage of the system:

| System | Storage |
| --- | --- |
| Windows | Windows data protection (DPAPI) |
| macOS, iOS | Keychain |
| Linux | Secret Service |
| Android | Android Keystore |

If there is no system storage, the program encrypts the passwords itself, and such protection is weaker. Everything is described in detail in [privacy-policy.md](privacy-policy.md).

On Linux it is the keyring of the desktop, GNOME Keyring or KWallet. While it is locked, the program neither fills in the saved passwords nor keeps new ones, and synchronisation waits. The passwords stay in the storage: unlock the keyring and start the program again.

On a computer you can run several copies of the program, like WinBox, a window per router. Before each write a copy reads the file again and puts its change over what is in it now. A router saved in one copy does not disappear because of a save in another. The same goes for settings, themes, snippets, tables, tunnels and passwords. Routers and passwords that another copy saved appear when the connection window opens. Settings changed by another copy show in this one after a restart.

Beside the saved routers, snippets, themes, Docker templates and settings lies a file `*.records.json` with the same entries. If the file of a list disappears or a power cut leaves it empty, the list comes back from there. A file that is there but cannot be read stays as it is, and the connection window says so in place of the list. To get the list back, move `routers.json` out of the data folder and start the program again.

Versions up to and including 1.4 do not read the list of routers if a router in it has "RADIUS account" ticked, and the snippets if a snippet lies in a folder or has "Keys" ticked. Before going back to 1.4 with the same data folder, untick these and take the snippets out of folders.

### Synchronisation

Synchronisation keeps the saved routers and the rest of your work alike on computers, phones and the page on GitHub Pages. Until you set it up, it is off, and the program sends nothing anywhere for it. Once set up, it sends only encrypted files and only to the services you picked. There is no server of the developer between your devices.

How to turn it on:

1. Open "Settings", "Synchronisation...", "Set up...".
2. Pick a service from the list below.
3. On an empty service set the password of a new vault. If the vault already exists, type its password or a code from another device.

#### What is synchronised

- Saved routers.
- Trusted fingerprints of certificates and host keys.
- Settings that do not depend on the device: language, theme, dark mode, accent colour and system colours, comments in tables, the question before removing from the router, hiding passwords, the check for new versions.
- Themes and terminal snippets.
- Docker templates. Their `.env` keeps the variable names without values.
- Named workspaces and the tunnels of each router.

"What goes" has a checkbox for each kind.

Passwords and keys of routers (passwords, SSH keys and their passphrases, SNMP privacy keys) go only with "Passwords and keys of the routers" ticked, and it starts unticked. On another device they go straight into its protected storage.

Each device keeps its own scale, device recognition while the address is typed, table and menu style, resource bar, drawing without the graphics card, connection window layout and number of terminal lines, and also table layouts, the unnamed workspace, the router menu view, the program window and the cache of menu descriptions.

#### Services

- A folder on a computer, on Android or in "Files" on iOS that Syncthing or the client of Dropbox, OneDrive, Yandex Disk, Mail.ru Cloud, Nextcloud, iCloud Drive keeps alike. Each device picks the folder itself, the program works only in its `networkhelm-sync` subfolder.
- Dropbox, the app folder Apps/NetworkHelm. The program sees nothing else there. You sign in in the browser, on a phone the browser returns to the program by itself. The page signs in only at https://networkhelm.vasmarfas.com/.
- Google Drive, the hidden folder of the app: it takes space on the drive but is not shown among the files. It works on a computer, Android and iOS. It does not work on the page: without its own server Google does not let a page sign in.
- Yandex Disk, the app folder Applications/NetworkHelm. It works everywhere, including the page at the same address.
- iCloud, the CloudKit container of the app, sign in with an Apple ID. It works everywhere. A computer and Android sign in through the page at the same address, and it passes the answer back to the program.
- WebDAV: Nextcloud, ownCloud, Synology, Yandex Disk (`https://webdav.yandex.ru`) or Mail.ru Cloud (`https://webdav.cloud.mail.ru`), with an app password made for NetworkHelm.
- S3: MinIO, Yandex Object Storage, Selectel or AWS, with a key for this bucket only.
- Git: a private repository on GitHub (a fine-grained token with Contents: Read and write), GitLab (a project token with the `api` scope and the Developer role, Maintainer if the branch is protected) or Gitea (`write:repository`), with a token for this repository only.
- Your NetworkHelm gateway: the server or the program on a computer with access from a browser turned on. It needs the address, user, password and an authenticator app code, for which the device gets a token.

The address of the service must start with https://. A server whose certificate the system does not trust asks about the fingerprint the same way a router does, over any window. But only if it is your own server: an IP address, a local name like nas.local, or a port other than 443, as with the gateway. A public service with an untrusted certificate is rejected: it means someone stands between you and it. If the system has no protected storage for keys, the window says that the program encrypts them itself.

#### Vault password

An empty service gets a new vault. Its password must be at least 12 characters long and not from the list of the most common passwords. Guessing it, by an estimate in the style of zxcvbn, must take more than 10^10 attempts. At 256 MiB of memory per attempt, 10^10 attempts are about a year of work for one graphics card. The line under the field says what makes the password weak.

"Make up a phrase" gives five words from the EFF list, about 64 bits. Such a search cannot reach them.

"Extra protection" adds a 128-bit secret key that is shown once: 26 letters and digits in groups of four. Without it a copy of the vault cannot be guessed at all. A new device needs it too, unless it takes the code of a device already in the vault.

**If you forget the password and lose all devices, the data cannot be opened: the service does not have the key.**

The key comes from the password through Argon2id, 256 MiB of memory and 3 passes. On a computer this is a few seconds, on an old phone longer. The password counts as the same however the system composes its letters. Each file is encrypted with XChaCha20-Poly1305 and checked on reading: a file changed on the service, put in place of another or brought back from the past is not taken. The service sees that you have a NetworkHelm vault, how many devices write to it, when they write, and its size to within 4 KiB.

#### Second device

If the service already has a vault, a second device joins it with the password. The other way is a code:

1. On a device already in the vault press "Show the code...". It asks for the password once more and for 60 seconds shows a QR code and the same code as text under it. The text cannot be selected, so it does not get to the clipboard.
2. On the new device pick "I have a code from another device" and type the text. A phone can take the QR code with its camera, it asks for the camera permission only at that moment.
3. Before joining, the window names the service and the devices of the vault. Join only if they are yours.

**The code opens all your data, do not show it to anyone.**

A folder code does not carry the folder itself, the new device picks its own. A WebDAV, S3, Git or gateway code carries the login of the device that showed it. So the service sees one login for both devices, and revoking it stops both. A device that does not have the memory for Argon2id also joins by a code.

#### How the exchange goes

A synchronisation round runs on start, two seconds after a change, at once when the window comes to the front, once a minute while the window is in front and once every 15 minutes while it is behind. The gateway reports a change at once. With the other services a change from another device shows within a minute while the program is in front. Changes made without a network wait and go with the next round.

Each router, password, snippet and setting is merged separately and field by field. If the port of a router was changed on one device and its comment on another, both changes stay. Of two changes to one field the later one wins.

A deletion is kept for 180 days. A device that comes back after a longer absence does not bring back what was deleted in that time. Of two copies of the program on one data folder one synchronises, the changes of the other go through it.

#### Synchronisation window

The window shows the service, how the last round went, and the "Synchronise now" button.

"Devices" shows this device, which you can rename, and the others with their system, program version and the time each was last in touch. A device updates its row with each written state, after a change of its name, system or version, and once a day. A device whose files left the service disappears from the list.

- "Turn off..." of another device asks for the current and the new password and creates a new data key. The device turned off reads nothing written after that, its files leave the service, and the other devices ask for the new password once. What it read before stays with the device turned off. Its login to the service is revoked in the settings of the service itself.
- "Change the password..." also asks for the current password. The data key stays the same, and the other devices go on without the new password. "Change the key of the data as well" is for a password someone else may have learned: an old copy of the vault in the history of the service or the sync client opens with the old password.
- "I forgot the password" sets a new password without the current one, and anyone who uses the device can do that. The data key changes together with the password, the other devices stop and ask for the new password, so a swap does not go unnoticed.
- With extra protection each new data key comes with a new secret key that is shown once. A device that asks for the new password needs it too.
- "Move to another service..." moves the whole vault with the same keys. Move the other devices too or give them a code.
- "Add a place..." keeps one more full copy of the vault in another service, picked as in the wizard. This device keeps all copies alike: devices of different places get each other's data through it. A new password or key made on a device of one place reaches the vaults of the other places with its next round. A place that did not answer shows under the state as a "Not synchronised with" line with the reason, the other places go on. A cloud can be only one place.
- "Remove" next to a place deletes the files of this device from it. The vault and the files of the other devices stay there for those who use it.
- "Turn off..." at the top erases the keys and the login to the service from this device and leaves the data on it. With "Also remove the vault from the service" ticked all devices stop, and the vault cannot be brought back. The data stays on each device.

#### Disputed fingerprints and old files

If two devices trust different keys for one address and port, synchronisation does not choose: each device keeps its key, and "Disputed fingerprints" shows both. Two routers behind one address, for example 192.168.88.1 at home and at work, also make such a dispute, because the fingerprint is kept per address and port. Without an answer each device keeps its own key. "Take the other" puts the key of the other device here. "Keep this one" sends this key to the others, and the question passes to them.

A file the service brought back from the past or that is written with an old key is shown under the state as "Not taken" with the reason.

A vault the service brought back from before a key change (from a backup or its own history) stops all devices. The device with the newer key says so, the others write nothing until the new password opens the vault. "Change the password...", then "I forgot the password" on the device that changed the key last puts a vault with the new key in place of the old one.

#### Synchronisation icon

Next to the settings, in the toolbar of a router and in the header of the connection window there is an icon:

- a cloud with a check mark: synchronised.
- two circular arrows: a round is running.
- a red cloud with an exclamation mark: a failure.

The icon opens the synchronisation window. While synchronisation is off, there is no icon.

#### Page in a browser

The page on GitHub Pages synchronises the same way as the program, only without a folder. The page reaches only a service that lets pages from other addresses read its answers (CORS).

- The NetworkHelm gateway lets the GitHub Pages page in, but the page cannot pin the certificate of the gateway. First open the address of the gateway in a browser tab and accept the certificate there.
- A WebDAV server or an S3 bucket lets the page in when the owner has allowed its address. The window warns about both when you pick the service.

Keys and remembered router passwords lie in the local storage of the browser under a WebCrypto key the page cannot export, and survive a reload. A copy of the browser profile does not open them, but a script from the same address will. The address of the page is shared by all GitHub Pages sites of one account. While the page is open, the keys are in its memory.

A phone takes the code with its camera, and the browser finds the code in the picture (Chromium on Android, ChromeOS and macOS). In other browsers type the text.

A page served by a gateway or a router has no synchronisation: it works with the data of that host. The data shown by the gateway of the program on a computer is synchronised by the program itself. A server gateway keeps its routers to itself and takes part only as a service for the other devices.

#### Compatibility and what was tested

Synchronisation came in 1.4.0. Named workspaces and tunnels saved before it go to other devices after the tab of their router is opened in 1.4.0 or later. An open tab shows their change from another device after it is opened again.

From 2.1, SwOS switches have their own record type. Older clients skip these records and keep them in the vault. To see the switch on every device, update each client. If the vault format requires a newer version, the app asks you to update before syncing.

The gateway gives each device that logs in its own token, but revokes them only all at once, with a new gateway password. Git keeps each write as a commit, so the repository grows by the size of the state every time.

Tested in 1.4.0: two copies of the program with different data folders through a WebDAV server, services on Apache mod_dav, MinIO and Gitea, an Android phone joined by a code and exchanged routers both ways. iOS, the phone camera and the page in a browser were not tested on real devices then.
