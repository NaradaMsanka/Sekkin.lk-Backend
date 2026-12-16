# Stage 1: Build the application using Maven
FROM maven:3.9.6-eclipse-temurin-21 AS build
WORKDIR /app

# Copy Maven mirror settings (avoids Maven Central 429 rate limits on shared CI/cloud runners)
COPY docker/maven-settings.xml ./maven-settings.xml

# Copy pom.xml and download dependencies first (for caching)
COPY pom.xml .
RUN mvn -B -s maven-settings.xml -Daether.transport.http.retryHandler.count=3 dependency:go-offline \
    || (sleep 5 && mvn -B -Daether.transport.http.retryHandler.count=3 dependency:go-offline)

# Copy the rest of the source code
COPY src ./src

# Build the jar file (skipping tests for faster build)
RUN mvn -B -s maven-settings.xml -Daether.transport.http.retryHandler.count=3 clean package -DskipTests \
    || (sleep 5 && mvn -B -Daether.transport.http.retryHandler.count=3 clean package -DskipTests)

# Stage 2: Run the application
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Create a non-root user and group
RUN addgroup -S appgroup && adduser -S appuser -G appgroup \
    && chown -R appuser:appgroup /app

# Copy the built jar file from the build stage
COPY --from=build --chown=appuser:appgroup /app/target/*.jar app.jar

USER appuser

# Expose port 8080
EXPOSE 8080

# Run the application
ENTRYPOINT ["java", "-jar", "app.jar"]
