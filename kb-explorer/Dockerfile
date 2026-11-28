# Build the static app, then serve it with nginx, which proxies the API and MCP to kb-server.
FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
# Type check and bundle; the test suite runs in development and CI, not in the image build.
RUN npx tsc -b && npx vite build

FROM nginx:alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 80
