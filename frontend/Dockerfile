# Frontend image: build the Angular app, serve it with nginx (non-root) and pass /api to the backend.
# The build context is the repository root (the app shows CHANGELOG.md, which lies outside frontend/):
#   docker build -f frontend/Dockerfile .   (compose and scripts/release.sh do this)
FROM node:24-alpine AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
# `npm run build` copies ../CHANGELOG.md (here /CHANGELOG.md) into public/, where the changelog page reads it
COPY CHANGELOG.md /CHANGELOG.md
RUN npm run build

FROM nginxinc/nginx-unprivileged:alpine
# links the ghcr.io package to its repository
LABEL org.opencontainers.image.source="https://github.com/Melonaris/personal-budget-planner"
# Filled into nginx.conf at start from the environment; the filter keeps nginx's own $variables untouched.
#   APP_VERSION   the footer's version (/version.json); empty = development-SNAPSHOT
#   BACKEND_HOST  the backend's name on the Docker network
#   LISTEN_PORT   the port nginx listens on inside the container
#   TRUSTED_PROXY the address or subnet of a reverse proxy in front whose X-Forwarded-For names the client. The default
#                 trusts nobody. Without it behind a proxy, all clients share one login rate limit.
ENV APP_VERSION="" BACKEND_HOST="backend" LISTEN_PORT="8080" TRUSTED_PROXY="127.0.0.1" \
    NGINX_ENVSUBST_FILTER="^(APP_VERSION|BACKEND_HOST|LISTEN_PORT|TRUSTED_PROXY)$"
COPY frontend/nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist/frontend/browser /usr/share/nginx/html
EXPOSE 8080
