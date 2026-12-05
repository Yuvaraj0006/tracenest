# ── Stage 1: Build React + Vite production bundle ────────────────────────────
FROM node:20-alpine AS builder
WORKDIR /build

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html vite.config.js ./
COPY public ./public
COPY src ./src

ARG VITE_API_BASE_URL=/api
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

RUN npm run build

# ── Stage 2: Serve static assets & reverse proxy /api via non-root Nginx ───────
FROM nginxinc/nginx-unprivileged:1.27-alpine AS runtime

USER 0
RUN apk add --no-cache apache2-utils

COPY 15-tracenest-auth.sh /docker-entrypoint.d/15-tracenest-auth.sh
RUN sed -i 's/\r$//' /docker-entrypoint.d/15-tracenest-auth.sh && chmod 755 /docker-entrypoint.d/15-tracenest-auth.sh
USER 101

COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=builder --chown=101:101 /build/dist /usr/share/nginx/html

ENV BACKEND_HOST=backend
ENV BACKEND_PORT=8080
ENV NGINX_CLIENT_MAX_BODY_SIZE=10m
ENV TRACENEST_ADMIN_API_KEY=""
ENV UI_BASIC_AUTH_USER=""
ENV UI_BASIC_AUTH_PASSWORD=""

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz || exit 1
