FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY --chmod=755 mvnw ./mvnw
COPY pom.xml ./pom.xml
COPY src/main/ src/main/
RUN ./mvnw -B -ntp -Dmaven.test.skip=true package && cp target/film-booking-*.jar /app.jar

FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=build /app.jar ./app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
