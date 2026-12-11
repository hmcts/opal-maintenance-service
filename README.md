# Opal Maintenance Service

Opal Maintenance Service is a Java 21 Spring Boot service responsible for Opal maintenance operations and Flyway database migrations.

Build notification setup and operation are described in [Build alerts](docs/BUILD_ALERTS.md).

The [Major Creditor Header API](docs/MAJOR_CREDITOR_HEADER.md) records its
agreed response and outstanding runtime delivery dependencies.

## Getting Started

### Prerequisites

- [JDK 21](https://java.com)
- [Docker](https://docker.com) with Docker Compose

The repository includes the Gradle wrapper, so a separate Gradle installation is not required.

## Building and deploying the application

### Running the application

#### Environment variables

The service starts locally with safe defaults. Export integration values only
for the flow you intend to exercise; never place real credentials in tracked
files.

Authentication flows require approved Azure AD application values:

```bash / zsh
export AAD_CLIENT_ID='<application-client-id>'
export AAD_CLIENT_SECRET='<application-client-secret>'
export AAD_TENANT_ID='<tenant-id>'
```

Online LaunchDarkly evaluation requires the SDK key and both settings below.
Otherwise, standalone Docker Compose keeps LaunchDarkly disabled and offline:

```bash / zsh
export LAUNCH_DARKLY_ENABLED=true
export LAUNCH_DARKLY_OFFLINE_MODE=false
export LAUNCH_DARKLY_SDK_KEY='<sdk-key-from-approved-secret-store>'
```

The test user is needed only for optional authenticated diagnostic flows. Those
flows require testing support. Standalone Compose enables it by default; for
Gradle/IDE runs, enable it explicitly:

```bash / zsh
export TESTING_SUPPORT_ENDPOINTS_ENABLED=true
export OPAL_TEST_USER_EMAIL='<test-account-email>'
export OPAL_TEST_USER_PASSWORD='<test-account-password>'
```

For the optional Draft Casefile functional tests, set the service URL
environment variables described in [Testing](docs/TESTING.md#draft-casefile-deployed-api-journeys-po-10287).

The shared-infrastructure Docker workflow can create its own ignored
`.env.shared` file. From the `opal-shared-infrastructure` directory, run
`./bin/create_env.sh`. Direct Gradle or IDE runs instead use values exported in
the current terminal or set in the IDE run configuration.

#### Caching

When the service runs directly on the JVM from IntelliJ or Gradle, Redis-backed caching is disabled by default and the service uses an in-process concurrent-map cache. Restarting the process clears this local cache. To use a Redis instance available on the host, set:

```bash / zsh
export OPAL_REDIS_ENABLED=true
export REDIS_CONNECTION_STRING=redis://localhost:6379
```

Redis values are JSON serialized. Cache entries use `OPAL_REDIS_TTL_DURATION`, which defaults to `8H`.

The cache manager is application-wide for Spring-managed reference-data caches. The `opal-common-lib` direct Redis User State path remains separate and unchanged by this cache-manager configuration.

The recommended shared-infrastructure Docker workflow enables Redis and connects to the shared `redis` service. The standalone Compose workflow also enables its bundled Redis service.

The standalone `docker-compose.yml` starts Redis, explicitly enables Redis-backed caching, and configures the service to use `redis://redis:6379` on the Compose network. Start the complete environment with:

```bash / zsh
./gradlew assemble && docker compose up --build
```

To view the cache - when running against local Redis - Intellij has a free plugin called Redis Helper.
However, if you want to view the cache in staging the plugin doesn't support SSL. Instead, install:

```bash
brew install --cask another-redis-desktop-manager
sudo xattr -rd com.apple.quarantine /Applications/Another\ Redis\ Desktop\ Manager.app
```

To run only the standalone Redis container:

```bash / zsh
docker compose up redis
```

**WARNING** - As of 10/02/2026 the recommended docker approach is "Approach 4: Docker with external dependencies"
#### Approach 1: Dev Application (No existing dependencies)

The simplest way to run the application is using the `bootTestRun` Gradle task:

```bash / zsh
  ./gradlew bootTestRun
```

This task has no dependencies and starts up a Postgres database in Docker using [Testcontainers](https://testcontainers.com).
The database is available on `jdbc:postgresql://localhost:5432/opal-maintenance-db` with username and password `opal-maintenance`.

To persist the database between application restarts set the environment variable `TESTCONTAINERS_REUSE_ENABLE` to `true`.
Note this does **not** persist data if the Docker container is manually stopped, or through laptop restarts).

#### Approach 2: Dev Application (With existing dependencies)

Use the standard Spring Boot `run` Gradle task:

```bash / zsh
  ./gradlew run
```

This approach can be used if a database is already running and may be preferred if the lack of long-term data persistence
from the previous approach is an issue for development.

#### Approach 3: Docker

The Dockerfile copies the assembled boot jar from `build/libs`; Docker Compose
does not build the Java artifact. From a fresh checkout, assemble the jar,
rebuild the image, and start the services with:

```bash / zsh
./gradlew assemble && docker compose up --build
```

To assemble the current application jar, rebuild the image, and start Docker Compose in one command, run:

```bash / zsh
./bin/run-in-docker.sh
```

For more information:

```bash / zsh
./bin/run-in-docker.sh -h
```
The script always assembles the current jar and invokes `docker compose up --build`, avoiding stale application artifacts. Use `--clean` when a clean Gradle build is required. Whenever any variable is changed or any other script regarding docker image/container build, the suggested way to ensure all is cleaned up properly is by this command:

**Bash**:
```bash
docker-compose rm
```
**Zsh**:
```zsh
docker compose rm
```

It clears stopped containers correctly. Might consider removing clutter of images too, especially the ones fiddled with:

```bash / zsh
docker images

docker image rm <image-id>
```

There is no need to remove postgres and java or similar core images.


#### Approach 4: Docker with external dependencies (e.g. Redis, postgres, azure service bus, user service, logging service, etc) - Recommended approach for development

Ensure you have pulled `opal-shared-infrastructure`, which contains the scripts
that support the shared Docker environment.

To run the dependencies in Docker and Maintenance Service in IntelliJ, follow
the [local development guide](docs/LOCAL_DEVELOPMENT.md).

Draft Casefile PDPO logs use `RM_DRAFT_CASEFILE` as the individual identifier
type. The logging-service database must include this value in
`t_pdpo_identifier_individual_type_enum` before it can persist these logs.

First ensure all repositories are downloaded in the same parent directory.
To do this automatically you can run the following command from the opal-shared-infrastructure directory:
```bash / zsh
./bin/pull_all_repos.sh
```

Secondly you will need to ensure you have the required environment variables set up in a .env.shared file in the opal-shared-infrastructure/docker-files/ directory. You can use the following command to create this file with the required variables:
```bash / zsh
./bin/create_env.sh
```

Finally to run the application with all external dependencies using docker you can run the following command from the opal-shared-infrastructure directory:
```bash / zsh
./docker-files/scripts/opalBuild.sh -lb
```
Full details of this script and the arguments can be found within the opal-shared-infrastructure repository

* [Link to file on Github](https://github.com/hmcts/opal-shared-infrastructure/blob/master/docker-files/scripts/scripts-readme.md)
* [Link to file locally](../opal-shared-infrastructure/docker-files/scripts/scripts-readme.md)

### Verifying application startup

Check the health and Prometheus endpoints after starting the application:

```bash
curl http://localhost:4551/health
curl http://localhost:4551/prometheus
```


You should get a response similar to this:

```
  {"status":"UP","diskSpace":{"status":"UP","total":249644974080,"free":137188298752,"threshold":10485760}}
```

### Building the application

The project uses [Gradle](https://gradle.org) as a build tool. It already contains
`./gradlew` wrapper script, so there's no need to install gradle.

To build the project execute the following command:

```bash
./gradlew build
```

### Test tasks

Run individual suites when focused feedback is more useful:

```bash
./gradlew test
./gradlew dbUnitTest
./gradlew integration
./gradlew functional
./gradlew smoke
```

Functional and smoke tests require a suitable running service and use `TEST_URL`, which defaults to `http://localhost:4551`. See [Testing](docs/TESTING.md) for suite details, focused commands, and evidence expectations.

### Optional Bruno API checks

The [Bruno collection](bruno) contains requests for the service. See the
[collection guide](bruno/README.md) for setup and use.

### Synthetic Draft Casefile cleanup

The opt-in test cleanup API removes eligible caller-owned `SUBMITTED` drafts
using the ID returned by the real POST journey. Its application default is disabled;
local Docker and dev/staging pipeline overlays enable testing support. The base
Helm chart also enables it for shared staging (`global.environment: stg`),
with other environments disabled by default, including production. The spelling
`global.environment: staging` does not match this selector; an agreed non-live
deployment using that spelling must explicitly set the Helm value
`java.environment.TESTING_SUPPORT_ENDPOINTS_ENABLED` to `true`. Cleanup requires
normal bearer authentication, permission 21 in the stored draft's BU and a matching
submitter. It uses the shared testing-support flag with no per-endpoint identity
settings. See [Synthetic Draft Casefile test cleanup](docs/DRAFT_CASEFILE_TEST_CLEANUP.md)
for the request contract, operator configuration, ownership restrictions and
Cypress capture/cleanup handoff, and [Testing](docs/TESTING.md#synthetic-draft-casefile-cleanup)
for service verification. GET retrieval and frontend changes are separate work.

## Database migrations

Schema migrations are stored in `src/main/resources/db/migration/ddl`. Environment data migrations are stored under `src/main/resources/db/migration/data`.

`RUN_DB_MIGRATION_ON_STARTUP` controls whether Flyway applies migrations when the application starts. When disabled, the application verifies that all migrations have already been applied. `FLYWAY_LOCATIONS` selects which migration locations are used.

Treat committed or deployed migrations as immutable. Add a new versioned migration for subsequent database changes.

See [Database Migrations](docs/DATABASE_MIGRATIONS.md) for ownership, naming, environment scope, safe authoring, validation, and recovery guidance.

## OpenAPI

Endpoint contracts are stored under `src/main/resources/openapi`. The build bundles those documents and generates
Spring API interfaces and models before compiling the application.

Resource-specific component names are prefixed with their OpenAPI filename when bundled. For example,
`ReferenceDataItem` in `Result.yaml` becomes `ResultReferenceDataItem`. Components in `common.yaml`,
`CommonObjects.yaml`, and `types.yaml` retain their declared names.

Use `common.yaml` for shared technical API components, `types.yaml` for reusable value types,
`CommonObjects.yaml` for canonical RM business objects, resource files such as `Casefile.yaml` for resource-owned
aggregates and lifecycle objects, and endpoint files such as `DraftCasefile.yaml` for paths and operation-specific
request and response schemas. See [OpenAPI Guidelines](docs/OPENAPI_GUIDELINES.md) for ownership, naming, references,
request/response boundaries, and verification rules.

```bash
./gradlew bundleOpenApi
./gradlew openApiGenerate
./gradlew compileJava
```

When the application is running, its OpenAPI documentation is available at:

- [Swagger UI](http://localhost:4551/swagger-ui/index.html)
- [OpenAPI JSON](http://localhost:4551/v3/api-docs)

## Development guidance

Follow [AGENTS.md](AGENTS.md) for repository routing and safeguards. Detailed guidance is in [Repository Guidelines](docs/REPO_GUIDELINES.md), [Testing](docs/TESTING.md), [Contributing](docs/CONTRIBUTING.md), and [Code Review Guidelines](docs/CODE_REVIEW_GUIDELINES.md).

Shared Opal Codex skills can be installed from the sibling `opal-dev-agent-skills` repository with `opal-skills install backend`. The checked-in repository documentation remains the authority for this service.

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for details.

Applicant account details: see [the endpoint and local LLD mapping](docs/APPLICANT_ACCOUNT_DETAILS.md).

Applicant At a Glance: see [the endpoint and mocked adapter boundary](docs/APPLICANT_ACCOUNT_AT_A_GLANCE.md).
