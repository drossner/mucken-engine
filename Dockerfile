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
# Copy frontend build output into static resources
COPY --from=frontend /web/.output/public/ src/main/resources/static/
RUN gradle shadowJar --no-daemon

# Stage 3: Runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=backend /app/build/libs/*-all.jar app.jar
COPY --from=backend /app/models/ models/
EXPOSE 8080
ENV PORT=8080
ENV MODEL_PATH_MUCK=models/rl_muck_model.bin
ENV MODEL_PATH_WENZ=models/rl_wenz_model.bin
CMD ["java", "-jar", "app.jar"]
