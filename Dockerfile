# Sword Forge server image (출시 전 배포 준비, 2026-12-11).
# Build: docker build -t sword-forge-server .   Run with SPRING_PROFILES_ACTIVE=prod (see deploy/compose.prod.yml).
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN ./gradlew --no-daemon -q dependencies > /dev/null || true
COPY src src
RUN ./gradlew --no-daemon -q bootJar -x test && cp build/libs/*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 swordforge
COPY --from=build /app.jar /app/app.jar
USER swordforge
EXPOSE 8080
ENV SPRING_PROFILES_ACTIVE=prod
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
