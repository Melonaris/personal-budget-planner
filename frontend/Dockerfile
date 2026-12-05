# Frontend image: build the Angular app, serve it with nginx (non-root) and pass /api to the backend.
FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npx ng build

FROM nginxinc/nginx-unprivileged:alpine
# links the ghcr.io package to its repository
LABEL org.opencontainers.image.source="https://github.com/Melonaris/personal-budget-planner"
# Filled into nginx.conf at start from the environment; the filter keeps nginx's own $variables untouched.
#   APP_VERSION   the footer's version (/version.json); empty = development-SNAPSHOT
#   BACKEND_HOST  the backend's name on the Docker network
#   LISTEN_PORT   the port nginx listens on inside the container
ENV APP_VERSION="" BACKEND_HOST="backend" LISTEN_PORT="8080" NGINX_ENVSUBST_FILTER="^(APP_VERSION|BACKEND_HOST|LISTEN_PORT)$"
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist/frontend/browser /usr/share/nginx/html
EXPOSE 8080
