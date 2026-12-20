# Runtime image only. The jar is built off the server by scripts/deploy-eb.sh
# and shipped in the deploy bundle as app.jar: the 2 GB Elastic Beanstalk
# instance must never run Maven (a cold Maven build there stalled the server
# for 14 minutes and took production down). Deploying a plain source zip now
# fails at once with "app.jar not found" instead.
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY app.jar app.jar
EXPOSE 8080

# JVM memory is sized relative to the container's cgroup memory limit, so
# the same image runs on a 512 MB Render pod and a 2 GB EB t3.small:
#
#   Container     Heap (65%)   Metaspace   Rest (GC/stacks/code/direct/overhead)
#   ─────────    ──────────   ─────────   ───────────────────────────────────
#   512 MB       ~330 MB      256 MB*     ~fails — over-commits, see note
#   2 GB         ~1.3 GB      256 MB      ~440 MB headroom
#
# *512 MB is below the structural floor for this Spring Boot 3 stack
#  (Hibernate + 129 JPA repos + AWS SDK + Tika = ~220 MB metaspace just
#  to boot). If deploying to a 512 MB host, override at runtime with
#  JAVA_TOOL_OPTIONS="-Xmx96m -XX:MaxMetaspaceSize=220m -XX:+UseSerialGC"
#  — see the previous commit for why that's the only workable 512 MB
#  profile. On ≥1 GB hosts the defaults below are correct.
ENTRYPOINT ["java", \
    "-XX:MaxRAMPercentage=65.0", \
    "-XX:InitialRAMPercentage=50.0", \
    "-XX:MaxMetaspaceSize=256m", \
    "-XX:MetaspaceSize=128m", \
    "-XX:ReservedCodeCacheSize=48m", \
    "-XX:MaxDirectMemorySize=64m", \
    "-Xss256k", \
    "-XX:+ExitOnOutOfMemoryError", \
    "-XX:+HeapDumpOnOutOfMemoryError", \
    "-XX:HeapDumpPath=/tmp/heapdump.hprof", \
    "-Dspring.profiles.active=prod", \
    "-jar", "app.jar"]
