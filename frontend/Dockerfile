# Frontend image: build the Angular app, serve it with nginx (non-root) and pass /api to the backend.
FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npx ng build

FROM nginxinc/nginx-unprivileged:alpine
# filled in at start from the environment; the filter keeps nginx's own $variables untouched
ENV APP_VERSION="" NGINX_ENVSUBST_FILTER="^APP_VERSION$"
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist/frontend/browser /usr/share/nginx/html
EXPOSE 8080
