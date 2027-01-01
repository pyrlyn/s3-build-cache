---
title: Modules
tags:
  - s3-build-cache
  - module
---

# Modules

The repository is a single Gradle project. All production code is in the package
`dev.pyrlyn.s3buildcache` under [src/main/kotlin](../src/main/kotlin). How the classes work
together is described in [[Architecture]].

## S3BuildCachePlugin

[S3BuildCachePlugin.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/S3BuildCachePlugin.kt). The settings plugin behind the id
`io.github.pyrlyn.s3-build-cache` (declared in [build.gradle.kts](../build.gradle.kts)).
`apply(settings)` registers `S3BuildCache` with `S3BuildCacheServiceFactory`.

## S3BuildCache

[S3BuildCache.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/S3BuildCache.kt). The configuration type used as
`buildCache { remote<S3BuildCache> { ... } }`. An abstract class extending Gradle's
`AbstractBuildCache`, with mutable properties and their defaults: endpoint, bucket, region,
credentials, path style, prefix, `isPull`, HTTP tuning, checksum mode, multipart sizes, the size
limit (`maxSizeBytes`, with `maxSizeMb` as a view of the same value in MiB) and
`lruRefreshAfterMs`. The constant `MIB` is defined here. The settings are listed in
[[Usage#Configuration]].

## S3BuildCacheServiceFactory

[S3BuildCacheServiceFactory.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/S3BuildCacheServiceFactory.kt). Implements Gradle's
`BuildCacheServiceFactory<S3BuildCache>`.

- `createBuildCacheService(config, describer)`: checks `bucket`, describes the cache and returns
  an `S3BuildCacheService`.
- `redactUserInfo(endpoint)`: masks a user name and password in the endpoint URL for that
  description.
- `parseChecksumCalculation(value)`: accepts `WHEN_SUPPORTED` or `WHEN_REQUIRED` (case and
  surrounding spaces ignored) and throws `IllegalArgumentException` otherwise.
- `optionsFrom(config, checksum)`: builds the `S3CacheOptions`.
- `buildClient(config, checksum)`: checks the credentials and the endpoint and builds the
  `S3Client`; see
  [[Architecture#Client configuration]].

Depends on the AWS SDK (`s3`, `apache-client`).

## S3CacheOptions

[S3CacheOptions.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/S3CacheOptions.kt). A data class with the run-time options of the
service: pull, push, multipart threshold and part size, multipart checksums, size limit, refresh
threshold and an optional temporary directory. Its constructor rejects a part size below 5 MiB
(`MIN_PART_SIZE`), a multipart threshold smaller than the part size, and a size limit that is not
positive.

## S3BuildCacheService

[S3BuildCacheService.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/S3BuildCacheService.kt). Implements Gradle's `BuildCacheService`
over an `S3Client`.

- `load(key, reader)` and `store(key, writer)`: the cache operations; see [[Architecture#Load]]
  and [[Architecture#Store]].
- `objectKey(key)`: the object key, `prefix + key.hashCode`.
- `refreshIfStale`, `multipartUpload`, `evictQuietly`, `listAll`: internal steps, visible to
  the tests.
- `close()`: evicts if the build stored something and a limit is set, then closes the client.
- `CONTENT_TYPE`: `application/vnd.gradle.build-cache-artifact.v2`.

## Eviction

[Eviction.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/Eviction.kt). `CacheObject(key, size, lastModified)` and the pure function
`selectForEviction(objects, maxSizeBytes)`, which returns the keys to delete; see
[[Architecture#Eviction]].

## Test suites

Two JVM test suites are declared in [build.gradle.kts](../build.gradle.kts), both on JUnit
Jupiter.

**`test`** in [src/test/kotlin](../src/test/kotlin), run by `./gradlew build`:

| File | What it covers |
| --- | --- |
| [EvictionTest.kt](../src/test/kotlin/dev/pyrlyn/s3buildcache/EvictionTest.kt) | `selectForEviction`: order, ties, empty input. |
| [FactoryTest.kt](../src/test/kotlin/dev/pyrlyn/s3buildcache/FactoryTest.kt) | Defaults, `maxSizeMb`, the factory and its description, missing bucket, checksum parsing, part size validation. |
| [S3BuildCacheServiceMockTest.kt](../src/test/kotlin/dev/pyrlyn/s3buildcache/S3BuildCacheServiceMockTest.kt) | The service against a mocked `S3Client` (MockK): keys, hits and misses, errors, single and multipart stores, abort on failure, eviction, refresh. |
| [FakeS3ServiceTest.kt](../src/test/kotlin/dev/pyrlyn/s3buildcache/FakeS3ServiceTest.kt) | The service through the real SDK against `FakeS3`, an in-memory path-style S3 server (GET, PUT, HEAD, list, delete) defined in the same file. |
| [QaSweepRegressionTest.kt](../src/test/kotlin/dev/pyrlyn/s3buildcache/QaSweepRegressionTest.kt) | Rejected settings (blank bucket, half-set or blank credentials, bad endpoint, `maxSizeMb` overflow), the endpoint masked in the description, multipart for entries larger than a byte array. |
| [GradleCacheIntegrationTest.kt](../src/test/kotlin/dev/pyrlyn/s3buildcache/GradleCacheIntegrationTest.kt) | Real Gradle builds through TestKit against `FakeS3`: an output is restored from the cache only with matching inputs and prefix; a build evicts once, after its last store. |

**`e2eTest`** in [src/e2eTest/kotlin](../src/e2eTest/kotlin), run by `./gradlew e2eTest`:
[MinioE2ETest.kt](../src/e2eTest/kotlin/dev/pyrlyn/s3buildcache/MinioE2ETest.kt) starts MinIO
with Testcontainers and checks round trips, misses, sharing between instances, prefix isolation,
read-only instances, multipart uploads, both checksum modes and eviction with refresh. It is
skipped when Docker is not available.

## Other folders

- [example/](../example): a consumer build that includes the plugin with `includeBuild("..")`
  and configures the cache from `S3_CACHE_*` environment variables. Its build script is empty; it
  exists to check that the plugin resolves.
- [brand/](../brand): the logo as SVG and PNG, described in [brand/README](../brand/README.md).
- [plan/](../plan): task folders; at present it holds only its README.
