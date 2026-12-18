FROM maven:3.9-eclipse-temurin-17-alpine AS build
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -q
COPY src ./src
RUN mvn clean package -Dmaven.test.skip=true -q

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/target/qms-backend-1.0.0.jar app.jar
EXPOSE 8080

# Render Free tier: 512 MB RAM total, 0.1 CPU. Very tight for this
# Spring Boot 3 stack. Budget on a 512 MB pod:
#   Container + kernel:        ~50 MB  (non-JVM, non-negotiable)
#   JVM native + GC + direct:  ~70 MB
#   Code cache:                ~32 MB
#   Thread stacks:             ~15 MB  (60 threads × 256k)
#   Metaspace:                 ~220 MB (129 JPA repos + Hibernate +
#                                       AWS SDK + Tika + PDF libs —
#                                       class metadata footprint is
#                                       largely fixed, not tunable down)
#   Heap:                      ~120 MB (what's left; -Xmx128m)
#   ─────────────────────────────
#   Total:                     ~507 MB (5 MB slack)
#
# Known risks with this budget:
#   - Large uploads or report exports may push heap into GC thrashing
#   - A burst of concurrent requests may hit OutOfMemoryError
#
# The real fix is a larger instance. Render Starter at $7/mo still has
# 512 MB but 5× CPU (= much faster cold boot + no auto-sleep); Render
# Standard at $25/mo gives 2 GB and lifts both ceilings for good.
ENTRYPOINT ["java", \
    "-Xmx128m", \
    "-Xms96m", \
    "-XX:MaxMetaspaceSize=220m", \
    "-XX:MetaspaceSize=128m", \
    "-XX:ReservedCodeCacheSize=32m", \
    "-XX:MaxDirectMemorySize=32m", \
    "-Xss256k", \
    "-XX:+UseSerialGC", \
    "-XX:+ExitOnOutOfMemoryError", \
    "-XX:+HeapDumpOnOutOfMemoryError", \
    "-XX:HeapDumpPath=/tmp/heapdump.hprof", \
    "-Dspring.profiles.active=prod", \
    "-jar", "app.jar"]
