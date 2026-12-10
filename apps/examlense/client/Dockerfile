# Multi-stage build for the ExamLense React/Vite client.
# The runtime image is nginx: it serves the static build and proxies /api to the server.
# Build context is this directory (apps/examlense/client).

# Build stage pinned by digest (AET Service Development Guidelines, section 5); Dependabot bumps it.
FROM node:25-alpine@sha256:bdf2cca6fe3dabd014ea60163eca3f0f7015fbd5c7ee1b0e9ccb4ced6eb02ef4 AS build
WORKDIR /app
COPY package.json package-lock.json .npmrc ./
RUN npm ci
COPY . .
# `--mode production` is the default for `vite build`; .env.production is baked in here
# (VITE_API_BASE_URL=/examlense, base=/examlense/).
RUN npm run build

FROM nginx:1.30-alpine@sha256:8eb04fe3b385090e9aa02961f77398ad09b6bf33ab07f6669a5bb7acce22c0d3
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
