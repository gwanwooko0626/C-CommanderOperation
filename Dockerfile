FROM eclipse-temurin:21-jdk-alpine
WORKDIR /app
ENV TZ=Asia/Seoul
COPY Homepage.java index.html ./
RUN javac -encoding UTF-8 Homepage.java
EXPOSE 8080
CMD ["java", "-Dfile.encoding=UTF-8", "Homepage"]
