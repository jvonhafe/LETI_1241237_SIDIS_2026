# --- Stage 1: Build ---
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B package -DskipTests

# --- Stage 2: Runtime (non-root) ---
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -g 10001 aisafe && adduser -u 10001 -G aisafe -D aisafe
WORKDIR /app
RUN mkdir -p /app/logs /app/data && chown -R 10001:10001 /app
COPY --from=build --chown=10001:10001 /workspace/target/*.jar app.jar
USER 10001:10001
EXPOSE 8083 18083
ENTRYPOINT ["java", "-jar", "/app/app.jar"]