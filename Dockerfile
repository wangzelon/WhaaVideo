# syntax=docker/dockerfile:1.7
# ==========================================
# 阶段一：Maven 构建
# ==========================================
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /src

# 1. 先只拷贝 pom.xml，让依赖层与源码解耦
COPY pom.xml .

# 2. 配置阿里云 Maven 镜像
RUN mkdir -p /root/.m2 && \
    cat > /root/.m2/settings.xml <<'EOF'
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <mirrors>
    <mirror>
      <id>aliyun-public</id>
      <mirrorOf>central</mirrorOf>
      <name>Aliyun Public</name>
      <url>https://maven.aliyun.com/repository/public</url>
    </mirror>
  </mirrors>
</settings>
EOF

# 3. 预下载依赖（cache mount 持久化本地仓库，命中缓存后不再重下）
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -Dmaven.test.skip=true -Djava.net.preferIPv4Stack=true dependency:go-offline

# 4. 依赖就绪后再拷贝源码，改代码只重跑编译层
COPY src ./src

# 5. 打包
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -Dmaven.test.skip=true -Djava.net.preferIPv4Stack=true package

# ==========================================
# 阶段二：运行时镜像
# ==========================================
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

# 1. 换国内 apt 源并安装 ffmpeg（避免国外源超时；清华源对部分出口会 403，改用阿里云）
RUN set -eux; \
    if [ -f /etc/apt/sources.list ]; then \
      sed -i \
        -e 's|http://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|https://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|http://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|https://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|http://mirrors.tuna.tsinghua.edu.cn/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|https://mirrors.tuna.tsinghua.edu.cn/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        /etc/apt/sources.list; \
    fi; \
    if [ -f /etc/apt/sources.list.d/ubuntu.sources ]; then \
      sed -i \
        -e 's|http://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|https://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|http://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        -e 's|https://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
        /etc/apt/sources.list.d/ubuntu.sources; \
    fi; \
    apt-get -o Acquire::Retries=5 update \
    && apt-get -o Acquire::Retries=5 install --no-install-recommends -y \
        ffmpeg \
        ca-certificates \
        curl \
        python3 \
        python3-pip \
    && pip3 install --no-cache-dir \
        -i https://mirrors.aliyun.com/pypi/simple/ \
        --trusted-host mirrors.aliyun.com \
        yt-dlp \
    && yt-dlp --version \
    && rm -rf /var/lib/apt/lists/*

# 2. 拷贝构建产物
COPY --from=build /src/target/whaa-video-*.jar /app/app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
