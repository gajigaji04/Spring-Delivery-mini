# 테스트는 Docker와 기존 앱의 마이그레이션 파일이 필요해 이미지 빌드에서는 빼고 CI에서 실행한다
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# 의존성 정의를 먼저 복사해 소스만 바뀐 경우 의존성 다운로드 레이어를 재사용
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -ntp -q dependency:go-offline

COPY src src
RUN ./mvnw -B -ntp package -Dmaven.test.skip=true

# 실행에는 JRE만 있으면 된다
FROM eclipse-temurin:21-jre
WORKDIR /app

# root가 아닌 사용자로 실행
RUN groupadd --system app && useradd --system --gid app app
USER app

COPY --from=build /workspace/target/delivery-backoffice-*.jar app.jar

# 접속 정보와 JWT_SECRET은 이미지에 넣지 않고 실행할 때 환경변수로 받는다
EXPOSE 8092
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
