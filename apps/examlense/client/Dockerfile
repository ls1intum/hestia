# Multi-stage build for the ExamLense React/Vite client.
# The runtime image is nginx: it serves the static build and proxies /api to the server.
# Build context is this directory (apps/examlense/client).

FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json .npmrc ./
RUN npm ci
COPY . .
# `--mode production` is the default for `vite build`; .env.production is baked in here
# (VITE_API_BASE_URL=/examlense, base=/examlense/).
RUN npm run build

FROM nginx:1.31-alpine@sha256:7fc0fb4af7bf006aeb31aea88069976060f8f0a0a86b667126742cc17f4e31ae
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
