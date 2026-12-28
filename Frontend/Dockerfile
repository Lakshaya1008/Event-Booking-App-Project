# syntax=docker/dockerfile:1

FROM node:26-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
# Vite bakes these in at build time. They are public values (no secrets).
ARG VITE_KEYCLOAK_AUTHORITY
ARG VITE_KEYCLOAK_CLIENT_ID
ARG VITE_REDIRECT_URI
ARG VITE_POST_LOGOUT_REDIRECT_URI
RUN npm run build

FROM nginx:1.30-alpine AS runtime
# Security updates newer than the base image.
RUN apk upgrade --no-cache
COPY nginx.conf /etc/nginx/conf.d/default.conf
ARG VITE_KEYCLOAK_AUTHORITY
# https://login.example.com/realms/x -> https://login.example.com
RUN origin="$(echo "$VITE_KEYCLOAK_AUTHORITY" | cut -d/ -f1-3)" && test -n "$origin" \
    && sed -i "s|KEYCLOAK_ORIGIN|$origin|" /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
