FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY . .
RUN mkdir -p out && javac -encoding UTF-8 -d out $(find . -name "*.java")

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/out ./out
CMD ["java", "-cp", "out", "bot.Main"]