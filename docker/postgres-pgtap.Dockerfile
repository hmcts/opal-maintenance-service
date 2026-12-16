# Gradle supplies the Flyway image matching the application's resolved dependencies.
ARG FLYWAY_IMAGE
FROM ${FLYWAY_IMAGE} AS flyway

FROM postgres:17

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        postgresql-17-pgtap \
        libtap-parser-sourcehandler-pgtap-perl \
    && rm -rf /var/lib/apt/lists/*

COPY --from=flyway /flyway /flyway
COPY --from=flyway /opt/java/openjdk /flyway/jre
