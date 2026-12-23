# 화면 + 프록시 이미지 (compose의 web 프로필) — 빌드 컨텍스트는 frontend/
# 1단계: 빌드 — 테스트는 CI(frontend.yml)에서 실행
FROM node:24-alpine AS build
WORKDIR /workspace

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
# 화면·API·운영 관리 모듈이 모두 같은 주소(Nginx)로 열리므로 API 주소는 빈 값(같은 출처)
ENV VITE_API_BASE_URL="" VITE_STREAM_BASE_URL="" VITE_BACKOFFICE_ENABLED="true"
RUN npm run build

# 2단계: 실행 — 빌드 결과와 Nginx 설정만 포함
FROM nginx:1.28-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/dist /usr/share/nginx/html
EXPOSE 80
