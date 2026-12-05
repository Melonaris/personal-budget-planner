# Backend image: build with Maven, run on a plain JRE as a non-root user.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
# the wrapper script may have Windows line endings after a checkout on Windows
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
# tests need Docker (Testcontainers), so they run outside the image build: ./mvnw test
RUN ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:21-jre
# links the ghcr.io package to its repository
LABEL org.opencontainers.image.source="https://github.com/Melonaris/personal-budget-planner"
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
