# Multi-stage build for the HESTIA landing page (static React/Vite site, no backend).
# The runtime image is nginx serving the static build. Build context is this directory
# (apps/landing-page).

# Build stage pinned by digest (AET Service Development Guidelines, section 5); Dependabot bumps it.
FROM node:22-alpine@sha256:2dcba0c1231f6aeb65339ab6c76a46f4c1e5f697de5a48243abdcbf50edbc498 AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.30-alpine@sha256:8eb04fe3b385090e9aa02961f77398ad09b6bf33ab07f6669a5bb7acce22c0d3
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
