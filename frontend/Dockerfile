# compose의 web 프로필에서 화면과 프록시를 맡는다. 테스트는 CI에서 실행한다
FROM node:24-alpine AS build
WORKDIR /workspace

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
# 화면과 API가 같은 주소로 열리므로 API 주소는 비운다
ENV VITE_API_BASE_URL="" VITE_STREAM_BASE_URL="" VITE_BACKOFFICE_ENABLED="true"
RUN npm run build

# 실행에는 빌드 결과와 Nginx 설정만 있으면 된다
FROM nginx:1.28-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/dist /usr/share/nginx/html
EXPOSE 80
