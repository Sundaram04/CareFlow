FROM node:22-alpine AS build
WORKDIR /app
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ .
RUN npm test && npm run build

FROM caddy:2-alpine
COPY --from=build /app/dist /srv
COPY infra/Caddyfile infra/Caddyfile.railway infra/Caddyfile.public infra/Caddyfile.railway-interactive /etc/caddy/
EXPOSE 80 8080
ENV CARE_CADDY_CONFIG=/etc/caddy/Caddyfile.railway
CMD ["sh", "-ec", "exec caddy run --config \"$CARE_CADDY_CONFIG\" --adapter caddyfile"]
