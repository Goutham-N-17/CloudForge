# Message broker image: the jar built by ./mvnw -B clean verify on a
# pinned Java 21 runtime, run as an unprivileged user. Records are
# kept in /var/lib/cloudforge/broker/data; the broker requires the
# directory and its parent, the mount point of a named volume, to
# belong to its user.
#
#   docker build -t cloudforge-message-broker message-broker

FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b

ARG VERSION=dev
ARG REVISION=unknown

LABEL org.opencontainers.image.title="CloudForge Message Broker" \
      org.opencontainers.image.description="Durable partitioned topics with consumer offsets for CloudForge" \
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
       --shell /usr/sbin/nologin cloudforge \
    && install -d -o 10001 -g 10001 -m 700 /var/lib/cloudforge/broker

COPY target/message-broker-*.jar /opt/cloudforge/message-broker.jar

ENV CLOUDFORGE_BROKER_DATA_DIR=/var/lib/cloudforge/broker/data

USER 10001:10001

EXPOSE 8091

HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=3 \
    CMD curl --silent --fail --max-time 4 \
        "http://127.0.0.1:${CLOUDFORGE_BROKER_PORT:-8091}/broker/health" \
        > /dev/null || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/opt/cloudforge/message-broker.jar"]
