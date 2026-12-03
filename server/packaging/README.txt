NetworkHelm gateway

The gateway lets you use NetworkHelm in a browser. It serves the NetworkHelm page over HTTPS on port 8443 and
connects to your routers on behalf of the page. Java is included, there is nothing else to install.

Start
  Windows  Run networkhelm-gateway.bat. The window shows the admin password once. Closing the window stops the gateway.
  Linux    Run ./networkhelm-gateway.sh in a terminal, or install the gateway as a systemd service:
           the steps are in the comments of networkhelm-gateway.service.

Then open https://<address of this computer>:8443 and log in as admin. The certificate is self-signed and made at the
first start. The browser warns about it once: compare the SHA-256 in the browser's certificate details with the one
the gateway prints at every start.

To choose the password yourself, set NETWORKHELM_GATEWAY_PASSWORD before the first start.

Options, after the command
  --port 8443       the port, 8443 by default
  --host 0.0.0.0    the address to listen on, 0.0.0.0 by default (127.0.0.1 behind a reverse proxy)
  --public          answer any address, not only local networks. The authenticator code is then always asked
  --code            ask for a code from an authenticator app (Google Authenticator, Aegis, 2FAS and the like)

Environment variables
  NETWORKHELM_GATEWAY_HOME       the folder with the account, the certificate and the saved routers,
                                 ~/.networkhelm-gateway by default
  NETWORKHELM_GATEWAY_PASSWORD   the first-start password
  NETWORKHELM_GATEWAY_HOST, NETWORKHELM_GATEWAY_PORT, NETWORKHELM_GATEWAY_PUBLIC, NETWORKHELM_GATEWAY_CODE
                                 the same as the options above. PUBLIC and CODE take true or false
  JAVA_OPTS                      Java options, for example -Xmx256m

Changing the password
The program makes the change and exits. A running gateway notices it within a few seconds and closes its sessions.
  --set-password    a new password from NETWORKHELM_GATEWAY_PASSWORD, or typed twice if it is not set. Type the
                    current one to keep the saved router passwords (or set NETWORKHELM_GATEWAY_CURRENT_PASSWORD),
                    press Enter if it is lost
  --reset-password  a made-up password, shown once. The saved router passwords go to secrets.json.old
  --new-code        a new authenticator secret, for example after losing the phone

Routers by MAC address and the neighbors found by MNDP are those of the network segment this computer is in.

Full documentation: https://github.com/vasmarfas/networkhelm/blob/master/server/README.md
In Russian:         https://github.com/vasmarfas/networkhelm/blob/master/server/README.ru.md
