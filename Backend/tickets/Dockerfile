# syntax=docker/dockerfile:1

FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /workspace

# Copy pom first so dependency downloads can be cached between builds.
COPY pom.xml ./
RUN mvn -q -DskipTests dependency:go-offline

# Copy source and build the executable Spring Boot jar.
COPY src ./src
RUN mvn -q -DskipTests package

# noble: the image on newer Ubuntu carries an unused program (pebble) with known security problems.
FROM eclipse-temurin:21-jre-noble AS runtime
WORKDIR /app

# Security updates newer than the base image.
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/*

# Run as non-root user in the runtime image.
# The ids are fixed because the files in the storage volume belong to them.
RUN addgroup --system --gid 10001 spring && adduser --system --uid 10001 --ingroup spring spring \
    && install -d -o spring -g spring -m 700 /data/files
ENV STORAGE_DIR=/data/files
USER spring:spring

COPY --from=build /workspace/target/*.jar /app/app.jar

EXPOSE 8081
ENV SPRING_PROFILES_ACTIVE=prod
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

