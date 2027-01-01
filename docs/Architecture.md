---
title: Architecture
tags:
  - s3-build-cache
  - architecture
---

# Architecture

The plugin is one Gradle module with six source files in the package
`dev.pyrlyn.s3buildcache`. Gradle drives it through its build cache service interface.

```mermaid
flowchart LR
    settings["settings.gradle.kts<br/>buildCache { remote&lt;S3BuildCache&gt; }"] --> plugin[S3BuildCachePlugin]
    plugin -- "registers" --> factory[S3BuildCacheServiceFactory]
    settings -- "values" --> config[S3BuildCache]
    config --> factory
    factory -- "S3CacheOptions" --> service[S3BuildCacheService]
    factory -- "S3Client" --> service
    gradle[Gradle build cache] -- "load / store" --> service
    service --> evict[selectForEviction]
    service -- "GET, PUT, multipart,<br/>List, Delete, Copy" --> store[(S3-compatible store)]
```

## Components

- **`S3BuildCachePlugin`** is a `Plugin<Settings>`. Its only job is to register the pair
  `S3BuildCache` and `S3BuildCacheServiceFactory` with `settings.buildCache`.
- **`S3BuildCache`** is the configuration object the build script fills in. It extends Gradle's
  `AbstractBuildCache`, so `isEnabled` and `isPush` come from Gradle; the class adds `isPull` and
  the S3 settings.
- **`S3BuildCacheServiceFactory`** turns a configuration into a running service. It checks
  `bucket`, parses the checksum mode, describes the cache to Gradle (type `S3` plus endpoint,
  bucket, region, prefix, path style, pull, checksum mode and size limit; a user name and
  password inside the endpoint URL are masked), checks the credentials and the endpoint, builds
  the `S3Client` and copies the runtime settings into `S3CacheOptions`.
- **`S3CacheOptions`** is a plain data class with the settings the service needs at run time. It
  validates them in its constructor. Keeping it separate from the Gradle configuration lets the
  tests build a service without Gradle.
- **`S3BuildCacheService`** implements Gradle's `BuildCacheService`: `load`, `store` and `close`.
- **`selectForEviction`** in `Eviction.kt` is a pure function that picks which objects to delete.

## Load

1. If pull is off, return a miss without calling S3.
2. Send one `GetObject` for `<prefix><hash>` and hand the body stream to Gradle's reader. There
   is no `HEAD` request first.
3. `NoSuchKeyException` or any S3 error with status 404 is a miss. Any other failure becomes a
   `BuildCacheException`.
4. After a hit, when eviction is on and the object's `LastModified` is older than
   `lruRefreshAfterMs`, copy the object onto itself to refresh `LastModified`. A failed refresh
   is logged as a warning and does not affect the hit.

## Store

1. If push is off, return without calling S3.
2. An entry smaller than `multipartThresholdBytes` is written to memory and sent with one
   `PutObject`. An entry that does not fit in one byte array (about 2 GiB) takes the multipart
   path even when the threshold is set higher.
3. A larger entry is first written to a temporary file (in the JVM's `java.io.tmpdir` unless the
   options name another directory), then uploaded in parts of `multipartPartSizeBytes`. If any
   step fails, the upload is aborted with `AbortMultipartUpload` and the error is rethrown. The
   temporary file is always deleted.
4. Any failure becomes a `BuildCacheException`.
5. When a size limit is set, a successful store makes eviction run when the service closes.

Objects are written with the content type `application/vnd.gradle.build-cache-artifact.v2`.

## Eviction

Eviction is off unless `maxSizeBytes` (or `maxSizeMb`) is set. Gradle closes the service once, at
the end of the build; if the build stored at least one entry, `close` then lists every object under
the prefix with `ListObjectsV2`, following continuation tokens, and passes the entries to
`selectForEviction`. That function returns nothing when the total size is
within the limit; otherwise it returns the oldest objects by `LastModified`, ties broken by key,
until the rest fits. The service deletes them with `DeleteObjects` in batches of up to 1000.

S3 has no access time, so the order is an approximation of least recently used: the refresh on a
hit described under [[#Load]] is what moves a used entry to the young end.

Eviction never fails a build. Any error is logged as a warning. So is a listing that finds objects
but no name that looks like a cache entry (`<prefix>` and 32 hex digits): eviction cannot work then,
for example after a change of Gradle's key format.

> [!warning]
> Eviction lists the whole prefix once per build that stores something, one request per 1000
> objects. The README recommends a bucket lifecycle rule instead for very large prefixes. The limit
> can be exceeded until the running builds end, and parallel builds can race: an entry can be
> deleted just after another build read it, which is only a miss.

## Client configuration

`S3BuildCacheServiceFactory.buildClient` builds a synchronous `S3Client`:

- Credentials: static when `accessKeyId` and `secretAccessKey` are set, the AWS default provider
  chain when neither is. One without the other, or a blank value, is an error.
- HTTP: the pooled Apache client with the configured connection limit, connect and socket
  timeouts and connection time to live. The Netty client is excluded from the dependencies
  because only the async client needs it.
- Timeouts and retries: an overall API call timeout, a per-attempt timeout and the `STANDARD`
  retry mode.
- Addressing: the region, path style when requested, and an endpoint override when `endpoint` is
  set. The endpoint must be an `http` or `https` URL.
- Checksums: request checksum calculation as configured; response validation is always
  `WHEN_SUPPORTED`. With `WHEN_SUPPORTED` requests, multipart uploads also carry CRC32 per part.

## Design decisions

- **Content-addressed keys.** The object key is the prefix plus the Gradle cache key hash and
  nothing else, so sharing a cache between projects needs only the same bucket and prefix. The
  class comment of `S3BuildCacheService` states this.
- **No `HEAD` requests.** A load is one `GET` and a store is one `PUT`; the unit tests assert
  that no `HEAD` is sent.
- **Failures are cache failures, not build failures.** Load and store raise
  `BuildCacheException`; eviction and refresh errors are only logged.
- **Kotlin language level 2.2.** [build.gradle.kts](../build.gradle.kts) pins the API and
  language version so the plugin stays loadable by the Kotlin embedded in Gradle 9.x.
