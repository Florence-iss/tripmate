# Builds and runs the TripMate backend (used by Render). Tests run before pushing, not here,
# because they need the local database.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -q dependency:go-offline
COPY src src
RUN ./mvnw -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/tripmate_backend-0.0.1-SNAPSHOT.jar app.jar
# Fit in a small (512 MB) server: cap the Java heap and use the lightest garbage collector.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
