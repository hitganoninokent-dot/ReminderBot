# Builds the bot straight from source (JDK only, no Maven/Gradle needed).
# Expects your Java files at: src/main/java/bot/*.java
FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY src ./src
RUN mkdir out && javac -encoding UTF-8 -d out $(find src -name "*.java")
ENV DATA_DIR=/data
RUN mkdir -p /data
EXPOSE 8080
CMD ["java", "-cp", "out", "bot.Main"]
