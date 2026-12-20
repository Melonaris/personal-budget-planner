# Frontend images: the Angular app in two builds, each served by nginx (non-root). The nginx in front picks one by the
# session's mode: "runtime" (normal build, the last stage, so a plain build gives it) and "runtime-full" (full build).
# The build context is the repository root (the app shows CHANGELOG.md, which lies outside frontend/):
#   docker build -f frontend/Dockerfile [--target runtime-full] .   (compose and scripts/release.sh do this)
FROM node:24-alpine AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
# copy-changelog.mjs copies ../CHANGELOG.md (here /) into public/ and ../CHANGELOG.full.md into public-full/, which
# only the full build serves
COPY CHANGELOG.md CHANGELOG.full.md /
# production and production,full for every released image; local and local-full (the dev login) only for the local
# docker compose (docker-compose.yml)
ARG NG_NORMAL=production
ARG NG_FULL=production,full
RUN node scripts/copy-changelog.mjs \
 && npx ng build --configuration=$NG_NORMAL && npx ng build --configuration=$NG_FULL
# Release checks: no dev login in either build, nothing of full mode in the normal one, and the full one really is
# full. If a word of third-party code ever hits the pattern, narrow it; never drop the check.
RUN if [ "$NG_NORMAL" = production ]; then \
      if grep -rqE 'demo-normal|demo-full|/api/dev/|app-dev-login|login-enabled' dist/frontend dist/frontend-full; then \
        echo 'The dev login is in a release bundle' >&2; exit 1; fi; \
      full_id=$(sed -nE "s/.*BUILD_ID = '([0-9a-f]+)'.*/\1/p" src/app/sso/build-id.full.ts); \
      if [ -z "$full_id" ] || grep -rqiE "leave-full|vollzugriff|x-sso-mode|sso_mode|full access|full mode|changelog\.full|$full_id" dist/frontend \
         || [ -e dist/frontend/browser/CHANGELOG.full.md ]; then \
        echo 'The normal bundle contains something of full mode' >&2; exit 1; fi; \
      if ! grep -rq '/_sso/leave-full' dist/frontend-full || [ ! -e dist/frontend-full/browser/CHANGELOG.full.md ]; then \
        echo 'The full bundle has no leave-full button or no CHANGELOG.full.md' >&2; exit 1; fi; \
    fi

FROM nginxinc/nginx-unprivileged:alpine AS runtime-full
# links the ghcr.io package to its repository
LABEL org.opencontainers.image.source="https://github.com/Melonaris/personal-budget-planner"
# Filled into nginx.conf at start from the environment; the filter keeps nginx's own $variables untouched.
#   APP_VERSION   the footer's version (/version.json); empty = development-SNAPSHOT
#   LISTEN_PORT   the port nginx listens on inside the container
ENV APP_VERSION="" LISTEN_PORT="8080" NGINX_ENVSUBST_FILTER="^(APP_VERSION|LISTEN_PORT)$"
COPY frontend/nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist/frontend-full/browser /usr/share/nginx/html
EXPOSE 8080

FROM nginxinc/nginx-unprivileged:alpine AS runtime
LABEL org.opencontainers.image.source="https://github.com/Melonaris/personal-budget-planner"
ENV APP_VERSION="" LISTEN_PORT="8080" NGINX_ENVSUBST_FILTER="^(APP_VERSION|LISTEN_PORT)$"
COPY frontend/nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist/frontend/browser /usr/share/nginx/html
EXPOSE 8080
