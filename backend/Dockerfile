FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml ./pom.xml
RUN mvn -B dependency:go-offline
COPY backend/src ./src
RUN mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-jammy
RUN groupadd --system iot && useradd --system --gid iot --home-dir /app iot
WORKDIR /app
COPY --from=build --chown=iot:iot /build/target/iot-platform-2.0.0-SNAPSHOT.jar app.jar
USER iot
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
