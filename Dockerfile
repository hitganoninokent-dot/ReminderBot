# ---- build ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY src ./src
RUN mkdir out && javac -encoding UTF-8 -d out $(find src -name "*.java")

# ---- run ----
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/out ./out
COPY public ./public
ENV JAVA_TOOL_OPTIONS="-Xmx300m"
CMD ["java", "-cp", "out", "bot.Main"]
