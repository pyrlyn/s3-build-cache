# Toolchain

## Programs

| Program | How to install | Why here | Source |
| --- | --- | --- | --- |
| JDK 21+ (Temurin) | mise (machine) / `actions/setup-java` in CI | Runs Gradle and the plugins | https://github.com/adoptium/temurin-build |
| Gradle 9.8.2 | wrapper (`./gradlew`) | Build | https://github.com/gradle/gradle |
| Docker (Colima on macOS) | mise / system | Testcontainers MinIO for the e2e suite | https://github.com/abiosoft/colima |
| MinIO image `cgr.dev/chainguard/minio` | pulled by Testcontainers | S3-compatible store for e2e | https://github.com/chainguard-images/images |

## Gradle (`gradle/libs.versions.toml`)

| Package | Where | Source | Why here |
| --- | --- | --- | --- |
| org.jetbrains.kotlin.jvm | local | https://github.com/JetBrains/kotlin | Kotlin compiler plugin |
| com.vanniktech.maven.publish | local | https://github.com/vanniktech/gradle-maven-publish-plugin | Signed publishing to Maven Central (Central Portal), sources and javadoc jars |
| software.amazon.awssdk:s3, apache-client | local | https://github.com/aws/aws-sdk-java-v2 | S3 client of the build cache; S3 assertions in e2e |
| org.junit:junit-bom | local | https://github.com/junit-team/junit-framework | Tests |
| io.mockk:mockk | local | https://github.com/mockk/mockk | Unit test mocks |
| org.testcontainers:testcontainers-minio, -junit-jupiter | local | https://github.com/testcontainers/testcontainers-java | MinIO in e2e tests |
| gradleTestKit | local (Gradle) | https://github.com/gradle/gradle | Functional cache integration tests |


## GitHub Actions

| Package | Where | Source | Why here |
| --- | --- | --- | --- |
| actions/checkout, actions/setup-java, actions/upload-artifact | CI | https://github.com/actions | Build, test, artifacts |

The Maven Central workflow (`.github/workflows/publish-central.yml`) uses the same `actions/checkout` and `actions/setup-java`.
