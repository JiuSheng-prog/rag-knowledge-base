# syntax=docker/dockerfile:1

FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace

COPY pom.xml .
RUN mvn -B -q -DskipTests dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /workspace/target/documind.jar /app/documind.jar
RUN mkdir -p /app/data && chown -R 1001:1001 /app

USER 1001:1001
EXPOSE 8080

ENV SERVER_PORT=8080
ENTRYPOINT ["java", "-jar", "/app/documind.jar"]
