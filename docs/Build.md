---
title: Build and test
tags:
  - s3-build-cache
  - guide
---

# Build and test

## Toolchain

The full list with sources is in [toolchain.md](../toolchain.md).

- **JDK 21 or newer.** [settings.gradle.kts](../settings.gradle.kts) stops the build on an older
  JDK. No Gradle toolchain is pinned, so the build uses the JDK that runs Gradle. CI uses
  Temurin 21.
- **Gradle** through the wrapper (`./gradlew`); the version is in
  [gradle-wrapper.properties](../gradle/wrapper/gradle-wrapper.properties).
- **Kotlin**, with API and language version 2.2 so the plugin loads in Gradle 9.x.
- **Docker** for the end-to-end suite only. On macOS with Colima,
  [build.gradle.kts](../build.gradle.kts) points Testcontainers at the Colima socket when
  `DOCKER_HOST` is not set.

The versions of Kotlin, the AWS SDK, JUnit, MockK, Testcontainers and the
`com.vanniktech.maven.publish` plugin are in
[gradle/libs.versions.toml](../gradle/libs.versions.toml). Renovate ([renovate.json](../renovate.json)) keeps them current.

## Commands

```sh
./gradlew build                 # compile, unit tests, TestKit test against the in-process fake S3
./gradlew e2eTest               # end-to-end tests against MinIO in Docker
./gradlew publishToMavenLocal   # publish to ~/.m2 for local use
cd example && ../gradlew help   # check that the plugin resolves in a consumer build
```

`AGENTS.md` calls `./gradlew build` the fast check and `./gradlew e2eTest` the slow one.

## Tests

- `./gradlew build` runs the `test` suite. It needs no Docker and no network store: the
  integration tests talk to a fake S3 server started inside the test JVM.
- `./gradlew e2eTest` runs the `e2eTest` suite after `test` when both are requested. It starts
  MinIO through Testcontainers and is skipped when Docker is not available. The default image is
  `cgr.dev/chainguard/minio:latest`; override it with `-De2e.minioImage=...` or the `MINIO_IMAGE`
  environment variable.

What each test file covers is listed in [[Modules#Test suites]].

## Continuous integration

[.github/workflows/ci.yml](../.github/workflows/ci.yml) runs on pushes to `main` and on tags
`v*`. A pull request to `main` starts it once, when it is opened, reopened or marked ready for
review; drafts and later pushes start nothing. Comment `/ci` or `run ci` on the pull request to
run it for the last commit
([.github/workflows/ci-command.yml](../.github/workflows/ci-command.yml)). The build jobs use
`ubuntu-latest` and Temurin 21.

| Job | What it runs |
| --- | --- |
| `build` | `./gradlew --no-daemon build`, then uploads `build/libs/*.jar` as an artifact. |
| `e2e` | `docker info`, then `./gradlew --no-daemon e2eTest`; uploads the test reports on failure. |
| `publish` | Only on a `v*` tag, after `build` and `e2e`: `./gradlew --no-daemon publishAllPublicationsToGitHubPackagesRepository`. |
| `manual-result` | Only on a manual run, after `build` and `e2e`: copies the result to the commit. |

`build` and `e2e` run side by side, and a failure in one stops the run.

## Publishing

The plugin is published as `io.github.pyrlyn:s3-build-cache` together with the plugin marker for
`io.github.pyrlyn.s3-build-cache`. The group, version and POM data come from
[gradle.properties](../gradle.properties).

| Target | How |
| --- | --- |
| Maven Local | `./gradlew publishToMavenLocal`. |
| GitHub Packages | The `publish` job of the CI workflow on a tag `v*`, to `https://maven.pkg.github.com/pyrlyn/s3-build-cache`. Credentials come from `GITHUB_ACTOR` and `GITHUB_TOKEN`, or the Gradle properties `gpr.user` and `gpr.key`. |
| Maven Central | [.github/workflows/publish-central.yml](../.github/workflows/publish-central.yml) on a tag `v*`. It fails unless the tag equals `v<VERSION_NAME>`, then runs `./gradlew --no-daemon :build :publishToMavenCentral` with signing turned on. |

A push to `main` publishes nothing. GitHub Packages answers 409 Conflict to a version it already
has, so `VERSION_NAME` has to change before the next tag.

> [!note]
> The Maven Central workflow uploads a signed deployment to the Central Portal. According to the
> comment in the workflow, the deployment stays there until someone presses Publish.

> [!warning]
> Plain `./gradlew publish` targets every configured repository, including Maven Central, which
> is why CI calls the GitHub Packages task by name.

Signing is off in `gradle.properties` so local builds work without keys; the Maven Central
workflow turns it on and reads the keys and credentials from repository secrets.
