FROM eclipse-temurin:24-jdk-alpine AS build
WORKDIR /src
ENV MUZICE_WEB_ONLY=1
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradlew ./
COPY gradle/ gradle/
COPY web/ web/
RUN chmod +x gradlew && ./gradlew :web:installDist --no-daemon

FROM eclipse-temurin:24-jre-alpine
RUN apk add --no-cache ffmpeg
WORKDIR /app
COPY --from=build /src/web/build/install/web ./
ENV MUZICE_WEB_ONLY=1
EXPOSE 8080
CMD ["bin/web"]
