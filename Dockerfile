FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY src ./src
RUN mvn -q -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
RUN apt-get -o Acquire::Retries=5 update \
    && apt-get -o Acquire::Retries=5 install --no-install-recommends -y \
        ffmpeg ca-certificates curl \
    && rm -rf /var/lib/apt/lists/*
# 使用自带解释器的 Linux 独立包，避免依赖系统 Python 版本。
RUN curl -fsSL --retry 5 --retry-all-errors --connect-timeout 20 \
        -o /usr/local/bin/yt-dlp \
        https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp_linux \
    && chmod a+rx /usr/local/bin/yt-dlp \
    && yt-dlp --version
COPY --from=build /src/target/whaa-video-*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
