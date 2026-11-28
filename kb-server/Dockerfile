# Build the jar inside the image, so a fresh clone needs nothing but Docker.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon -q dependencies > /dev/null
COPY src src
RUN ./gradlew --no-daemon -q bootJar -x test

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /src/build/libs/kb-server-*-SNAPSHOT.jar application.jar
EXPOSE 8091
ENTRYPOINT ["java", "-jar", "/app/application.jar"]
