# --- Stage 1: Build ---
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B package -DskipTests

# --- Stage 2: Runtime (non-root) ---
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
# UID numérico: com runAsNonRoot, o Kubernetes recusa imagens cujo USER é um nome
RUN addgroup -S -g 10001 appgroup && adduser -S -u 10001 -G appgroup appuser

COPY --from=build /app/target/demo-0.0.1-SNAPSHOT.jar /app/app.jar
RUN mkdir -p /app/data && chown -R appuser:appgroup /app

USER 10001:10001
EXPOSE 8091 8081 9090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
