FROM node:22-alpine AS web-build
WORKDIR /src
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/ ./
RUN npm run build

FROM node:22-alpine AS h5-build
WORKDIR /src
COPY h5/package.json h5/package-lock.json ./
RUN npm ci
COPY h5/ ./
RUN npm run build

FROM nginx:1.30.4-alpine
COPY web/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=web-build /src/dist /usr/share/nginx/html
COPY --from=h5-build /src/dist /usr/share/nginx/html/h5
EXPOSE 80
