# ---- build stage: compile the Spring Boot jar ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

# ---- run stage: JRE + Elastic APM Java agent ----
FROM eclipse-temurin:21-jre
ARG APM_AGENT_VERSION=1.57.1
WORKDIR /app
RUN useradd --system --uid 10001 app
ADD --chmod=644 https://repo1.maven.org/maven2/co/elastic/apm/elastic-apm-agent/${APM_AGENT_VERSION}/elastic-apm-agent-${APM_AGENT_VERSION}.jar /app/elastic-apm-agent.jar
COPY --from=build --chown=app /src/target/apm-lab-app.jar /app/app.jar
USER app
EXPOSE 8080
# The agent is attached at JVM start; it reads its settings from ELASTIC_APM_* env vars
ENTRYPOINT ["java", "-javaagent:/app/elastic-apm-agent.jar", "-jar", "/app/app.jar"]
