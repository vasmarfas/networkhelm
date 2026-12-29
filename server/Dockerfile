# The gateway of NetworkHelm in a container: the browser opens https://<host>:8443 and goes to the routers through it.
# The jar comes first, then the image, both from the root of the repository:
#   ./gradlew :server:buildFatJar
#   docker build -t networkhelm-gateway server
# The account, the certificate and what the gateway keeps for the browser live in the volume /data.
# Java from 21.0.13.1 carries the fix of CVE-2026-114938 in the Base64 decoder. The runtime holds only the modules of the gateway, as
# gatewayModules in build.gradle.kts: 62 MB instead of the 159 MB of the whole JRE
FROM eclipse-temurin:21.0.13.1_2-jdk AS runtime
RUN jlink --add-modules java.base,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.security.sasl,java.xml,jdk.charsets,jdk.crypto.ec,jdk.jfr,jdk.unsupported \
    --strip-debug --no-header-files --no-man-pages --compress zip-6 --output /runtime \
    && test -s /runtime/legal/java.base/LICENSE

FROM ubuntu:24.04
RUN groupadd --system --gid 10001 networkhelm \
    && useradd --uid 10001 --gid networkhelm --home-dir /data --shell /usr/sbin/nologin networkhelm \
    && mkdir /data \
    && chown networkhelm /data
COPY --from=runtime /runtime /opt/java
COPY build/libs/networkhelm-gateway.jar /opt/networkhelm/networkhelm-gateway.jar
COPY --chmod=755 packaging/docker-entrypoint.sh /opt/networkhelm/docker-entrypoint.sh
ENV JAVA_HOME=/opt/java PATH=/opt/java/bin:$PATH LANG=C.UTF-8 NETWORKHELM_GATEWAY_HOME=/data
VOLUME /data
EXPOSE 8443
ENTRYPOINT ["/opt/networkhelm/docker-entrypoint.sh", "java", "-XX:-UseBASE64Intrinsics", "-jar", "/opt/networkhelm/networkhelm-gateway.jar"]
