# Dashboard image: the files built by npm run build, served by an
# unprivileged nginx that also proxies /api/ to the Control Plane.
# Settings come from the environment at run time.
#
#   (cd frontend && npm ci && npm run build)
#   docker build -t cloudforge-dashboard frontend

FROM nginxinc/nginx-unprivileged:1.30.6-alpine@sha256:f5116ed4606f3eb015dd4a8e28cb9b351476dc0ad4bc6e9f93b19cec130cdf03

ARG VERSION=dev
ARG REVISION=unknown

LABEL org.opencontainers.image.title="CloudForge Dashboard" \
      org.opencontainers.image.description="Web dashboard of the CloudForge Control Plane" \
      org.opencontainers.image.source="https://github.com/Goutham-N-17/CloudForge" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}"

# nginx with its security fixes: the base image pins the nginx of its
# build, so nginx comes again from nginx.org, signed with the key of the
# base image, without the modules the dashboard does not load. Then the
# security updates of the Alpine packages released after the base image.
USER root
RUN apk del --no-cache nginx-module-njs nginx-module-image-filter nginx-module-geoip nginx-module-xslt \
    && apk add --no-cache -X https://nginx.org/packages/alpine/v3.24/main nginx=1.30.9-r1 \
    && apk upgrade --no-cache \
    && rm -rf /etc/nginx/conf.d/* /etc/nginx/*.apk-new /usr/share/nginx/html/* \
    && chown -R 101:0 /etc/nginx /var/cache/nginx \
    && chmod -R g+w /etc/nginx /var/cache/nginx

COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY dist/ /usr/share/nginx/html/

USER 101:101

ENV CLOUDFORGE_DASHBOARD_ADDRESS=127.0.0.1 \
    CLOUDFORGE_DASHBOARD_PORT=8070 \
    CLOUDFORGE_CONTROL_PLANE_ADDRESS=127.0.0.1:8080

EXPOSE 8070

HEALTHCHECK --interval=10s --timeout=5s --start-period=10s --retries=3 \
    CMD wget --quiet --spider "http://${CLOUDFORGE_DASHBOARD_ADDRESS}:${CLOUDFORGE_DASHBOARD_PORT}/healthz" || exit 1
