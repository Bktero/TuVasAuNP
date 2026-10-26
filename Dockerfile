# Stage 1: Build the application
FROM gradle:jdk25 AS builder
WORKDIR /home/gradle/
COPY --chown=gradle:gradle . .
RUN gradle installDist --no-daemon

# Stage 2: Run the application
FROM eclipse-temurin:25-jre-alpine

# Import and run the Kotlin app
WORKDIR /app
COPY --from=builder /home/gradle/build/install/TuVasAuNp .
ENTRYPOINT ["/app/bin/TuVasAuNp" ]
