# Backend image: build with Maven, run on a plain JRE as a non-root user.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
# the wrapper script may have Windows line endings after a checkout on Windows
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
# Empty for every image that gets released. "dev" adds src/dev (the dev login, the demo data): only for the local
# docker compose (docker-compose.yml).
ARG MAVEN_PROFILES=""
# tests need Docker (Testcontainers), so they run outside the image build: ./mvnw test
RUN ./mvnw -B -q package -DskipTests ${MAVEN_PROFILES:+-P$MAVEN_PROFILES}
# A release jar must not contain the dev login or the demo data: no class of ch.personalbudget.dev, no
# application-dev.yml, no dev password or dev path.
RUN if [ -z "$MAVEN_PROFILES" ]; then \
      mkdir /tmp/jar && cd /tmp/jar && jar xf /build/target/budget-backend-*.jar BOOT-INF/classes \
      && if find BOOT-INF/classes -path '*ch/personalbudget/dev*' -o -name 'application-dev.yml' | grep -q . \
            || grep -rqaE 'demo-normal|demo-full|budget_dev_session|/api/dev/' BOOT-INF/classes; then \
           echo 'The dev login is in the release jar' >&2; exit 1; \
         fi; \
    fi

FROM eclipse-temurin:21-jre
# links the ghcr.io package to its repository
LABEL org.opencontainers.image.source="https://github.com/Melonaris/personal-budget-planner"
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
