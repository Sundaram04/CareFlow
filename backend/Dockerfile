ARG CAREFLOW_ARTIFACT_STAGE=build
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    for delay in 0 10 30; do sleep "$delay"; mvn -B -ntp -U verify && exit 0; done; exit 1

FROM scratch AS prebuilt
COPY ci-artifact/careflow-backend-0.1.0.jar /app/target/careflow-backend-0.1.0.jar

FROM ${CAREFLOW_ARTIFACT_STAGE} AS artifact

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN command -v curl >/dev/null || (apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*)
COPY --from=artifact /app/target/careflow-backend-0.1.0.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
