# syntax=docker/dockerfile:1.6
FROM node:22-bookworm-slim AS commerce-ui-builder
WORKDIR /workspace/commerce-ui
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund --loglevel=warn
COPY frontend ./
RUN npm run build

FROM maven:3.9.11-eclipse-temurin-17 AS builder
WORKDIR /workspace

COPY pom.xml .
RUN mvn -B -DskipTests dependency:go-offline

COPY src ./src
COPY --from=commerce-ui-builder /workspace/commerce-ui/dist ./src/main/resources/static
# BuildKit 缓存 /root/.m2/repository，避免同一台机器反复构建时重复下载依赖。
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /workspace/target/ecommerce-backend-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
