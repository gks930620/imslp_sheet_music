# ===== Stage 1: 빌드 스테이지 =====
FROM gradle:8-jdk17 AS builder

WORKDIR /build

# 프론트엔드 빌드를 위한 Node.js 20 설치 (gradle build 시 npm ci && npm run build 실행됨)
RUN apt-get update && apt-get install -y curl && \
    curl -fsSL https://deb.nodesource.com/setup_20.x | bash - && \
    apt-get install -y nodejs && \
    rm -rf /var/lib/apt/lists/*

# Gradle 파일 먼저 복사 (캐싱 활용)
COPY build.gradle settings.gradle ./
COPY gradle ./gradle

# 의존성 먼저 다운로드 (캐싱)
RUN gradle dependencies --no-daemon || true

# 소스코드 복사 및 빌드
# (gradle bootJar → processResources → frontendInstall(npm ci) → frontendBuild(npm run build) → dist를 static으로 복사)
COPY frontend ./frontend
COPY src ./src
RUN gradle bootJar --no-daemon -x test

# ===== Stage 2: 실행 스테이지 =====
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

# 시간대 설정 및 curl 설치 (헬스체크용)
ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata curl && \
    cp /usr/share/zoneinfo/$TZ /etc/localtime && \
    echo $TZ > /etc/timezone

# 업로드 디렉토리 생성
RUN mkdir -p /app/uploads

# JAR 파일 복사
COPY --from=builder /build/build/libs/*.jar app.jar

# 컨테이너가 사용할 포트 노출
EXPOSE 8080

# 헬스체크 (Railway 는 자체 healthcheckPath 를 쓴다. 이 HEALTHCHECK 는 docker run 으로 돌릴 때용)
# 포트는 prod 가 ${PORT:8080} 로 리슨하므로 같은 기준을 쓴다 — 8080 고정이면 Railway 가 다른 PORT 를
# 주입했을 때 컨테이너가 영구 unhealthy 가 된다.
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD curl -f "http://localhost:${PORT:-8080}/healthz" || exit 1

# ===== JVM 메모리 (03 §33-5) =====
# 쪽 이미지 렌더(GET /api/editions/{id}/pages/{page})가 힙을 크게 쓴다 — 실측 조판본 1쪽 49MB,
# 고해상도 스캔(내장 6154×8000px) 1쪽 126MB. 여기에 -Xmx 가 없으면 JVM 은 MaxRAMPercentage 기본값
# 25% 만 쓴다 → 컨테이너 1GB 면 힙 256MB 라 스캔 2장만 겹쳐도 OOM 이다.
#
# 절대값(-Xmx512m 등)을 박지 않는 이유: Railway 컨테이너 메모리를 아직 모르고, 플랜·설정이 바뀌면
# 박아 둔 숫자가 같이 틀린다(너무 작으면 OOM, 너무 크면 컨테이너 OOM-kill). 비율이면 따라간다.
#   · 60% 를 고른 근거 — 비힙(메타스페이스·코드캐시·스레드스택·직접버퍼)이 이 앱에서 200~300MB 다.
#     1GB 컨테이너: 힙 614MB + 비힙 ~300MB ≈ 한도 안. 70~75% 로 올리면 1GB 에서 컨테이너 OOM-kill 위험이 생긴다.
#     필요 힙은 상주분(~150MB) + 렌더 결과 LRU(64MB) + 126MB × 동시 렌더 수 → 동시 2 에서 ~466MB.
#   · -Xlog:gc+init: 첫 기동 로그에 실제 Heap Max Capacity 가 찍힌다. "운영 힙을 모른다"(§33-5)를
#     배포 로그 한 줄로 닫기 위한 것이고, 기동 때 한 번만 출력된다.
#   · ExitOnOutOfMemoryError: OOM 이 나면 반쯤 죽은 JVM 으로 버티지 않고 즉시 종료해 Railway 가 재시작하게 한다.
# ⚠️ JAVA_OPTS 는 Railway 서비스 변수로 덮어쓸 수 있다 — 컨테이너 메모리를 확인한 뒤
#    재빌드 없이 조절한다(예: 큰 컨테이너에서 비용을 묶으려면 "-Xmx1g …").
ENV JAVA_OPTS="-XX:MaxRAMPercentage=60.0 -XX:+ExitOnOutOfMemoryError -Xlog:gc+init=info:stdout"

# 애플리케이션 실행 (프로덕션 프로파일 사용)
# JAVA_OPTS 를 펼치려면 셸이 필요하고, exec 로 java 를 PID 1 로 남겨야 SIGTERM 이 그대로 전달된다
# (Railway 재배포/정지 시 graceful shutdown).
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dspring.profiles.active=prod -jar app.jar"]
