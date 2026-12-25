# Stage 1: Build Nuxt frontend
FROM node:22-alpine AS frontend
WORKDIR /web
COPY web/package.json web/package-lock.json* ./
RUN npm ci
COPY web/ .
RUN npx nuxt generate

# Stage 2: Build Kotlin backend
FROM gradle:9.8.1-jdk21 AS backend
WORKDIR /app
COPY build.gradle settings.gradle gradle.properties ./
COPY gradle/ gradle/
COPY src/ src/
COPY models/ models/
# Package only this build's frontend, not any stale local static resources.
COPY --from=frontend /web/.output/public/ frontend-dist/
RUN gradle -PfrontendDist=frontend-dist shadowJar --no-daemon

# Stage 3: Runtime
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 10001 mucken \
    && adduser -S -D -H -u 10001 -G mucken mucken
WORKDIR /app
COPY --from=backend /app/build/libs/*-all.jar app.jar
COPY --from=backend /app/models/ models/
# Runtime files stay root-owned and read-only to the application user.
RUN chmod -R a=rX /app
EXPOSE 8080
ENV PORT=8080
ENV MODEL_PATH_MUCK=models/rl_muck_model.bin
ENV MODEL_PATH_WENZ=models/rl_wenz_model.bin
ENV MODEL_PATH_BIDDING=models/bidding_v2.bin
USER 10001:10001
CMD ["java", "-jar", "app.jar"]
