# 경량 Java 21 (Eclipse Temurin Alpine) 기반 이미지 사용
FROM eclipse-temurin:21-jdk-alpine

# 작업 디렉토리 설정
WORKDIR /app

# 한국시간(KST) 자정 리셋 스케줄러가 정확히 동작하도록 타임존 설정
ENV TZ=Asia/Seoul

# Homepage.java 및 index.html 복사 및 컴파일
COPY Homepage.java index.html ./
RUN javac -encoding UTF-8 Homepage.java

# 클라우드 기본 포트 개방
EXPOSE 8080

# 24시간 웹 서버 실행
CMD ["java", "-Dfile.encoding=UTF-8", "Homepage"]
