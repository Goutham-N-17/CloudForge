# Control Plane image: the jar built by ./mvnw -B clean verify on a
# pinned Java 21 runtime, run as an unprivileged user. Settings and
# secrets come from the environment at run time, never from the image.
#
#   docker build -t cloudforge-control-plane control-plane

FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b

ARG VERSION=dev
ARG REVISION=unknown

LABEL org.opencontainers.image.title="CloudForge Control Plane" \
      org.opencontainers.image.description="API, scheduler and reconciliation of CloudForge" \
      org.opencontainers.image.source="https://github.com/Goutham-N-17/CloudForge" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}"

# Security updates of the Ubuntu packages released after the base
# image, and no pebble: the service manager of the base image is not
# used here and carried a vulnerable Go runtime (ADR-239).
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade --yes --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* /usr/bin/pebble

RUN groupadd --system --gid 10001 cloudforge \
    && useradd --system --uid 10001 --gid cloudforge \
       --home-dir /nonexistent --no-create-home \
       --shell /usr/sbin/nologin cloudforge

COPY target/control-plane-*.jar /opt/cloudforge/control-plane.jar

USER 10001:10001

EXPOSE 8080

# Readiness includes the platform database.
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --retries=3 \
    CMD curl --silent --fail --max-time 4 \
        "http://127.0.0.1:${CLOUDFORGE_SERVER_PORT:-8080}/actuator/health/readiness" \
        > /dev/null || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/opt/cloudforge/control-plane.jar"]
