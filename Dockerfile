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
# Start faster on a small CPU: only the quick Java compiler (this server mostly waits for Claude and Google).
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1"
# Start faster after sleeping (Class Data Sharing): unpack the app, start it once here as a practice run and save
# the Java classes it loaded, so each real start reads them ready-made instead of loading thousands again.
# The practice run stops as soon as the app is set up and never touches a database (checks off, dummy AI key).
RUN java -Djarmode=tools -jar app.jar extract --destination application && rm app.jar
RUN cd application && \
    AI_ENABLED=true ANTHROPIC_API_KEY=practice-run-only SUPABASE_URL=https://example.supabase.co \
    java -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh \
      -Dspring.flyway.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
      -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
      -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
      -jar app.jar
EXPOSE 8080
WORKDIR /app/application
ENTRYPOINT ["java", "-XX:SharedArchiveFile=app.jsa", "-jar", "app.jar"]
