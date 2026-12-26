---
title: Usage
tags:
  - s3-build-cache
  - guide
---

# Usage

The README is the reference for setup: it has the full parameter table and the settings for AWS
S3, Cloudflare R2 and MinIO. This note gives the short path and the rules the code enforces.

## Setup

1. Turn the build cache on in `gradle.properties`: `org.gradle.caching=true`.
2. Apply the plugin `io.github.pyrlyn.s3-build-cache` in `settings.gradle.kts` and configure
   `remote<S3BuildCache>`.
3. Pass credentials through environment variables, or leave them unset to use the AWS default
   provider chain. Do not commit them.

How to resolve the plugin (Maven Central, GitHub Packages or Maven Local) is covered in the
README sections on publishing and in [[Build#Publishing]].

## Example

From [example/settings.gradle.kts](../example/settings.gradle.kts), which includes the plugin
build directly:

```kotlin
import dev.pyrlyn.s3buildcache.S3BuildCache

plugins {
    id("io.github.pyrlyn.s3-build-cache")
}

val isCi = System.getenv("CI") != null

buildCache {
    local { isEnabled = !isCi }
    remote<S3BuildCache> {
        endpoint = System.getenv("S3_CACHE_ENDPOINT")   // null = AWS
        bucket = System.getenv("S3_CACHE_BUCKET") ?: "gradle-cache"
        region = System.getenv("S3_CACHE_REGION") ?: "us-east-1"
        accessKeyId = System.getenv("S3_CACHE_ACCESS_KEY_ID")
        secretAccessKey = System.getenv("S3_CACHE_SECRET_ACCESS_KEY")
        pathStyle = System.getenv("S3_CACHE_PATH_STYLE")?.toBoolean() ?: false
        prefix = "shared/"                              // same bucket+prefix = shared cache
        maxSizeMb = System.getenv("S3_CACHE_MAX_MB")?.toLong() // null = no eviction
        requestChecksumCalculation = System.getenv("S3_CACHE_CHECKSUMS") ?: "WHEN_SUPPORTED"
        isPull = true
        isPush = isCi
        isEnabled = System.getenv("S3_CACHE_BUCKET") != null
    }
}
```

Here every build reads from the cache and only CI writes to it.

## Configuration

The properties of `S3BuildCache` and their defaults, from
[S3BuildCache.kt](../src/main/kotlin/dev/pyrlyn/s3buildcache/S3BuildCache.kt):

| Property | Default | Meaning |
| --- | --- | --- |
| `endpoint` | `null` | Custom endpoint URL; `null` means AWS. |
| `bucket` | `null` | Required. |
| `region` | `us-east-1` | Bucket region. |
| `accessKeyId`, `secretAccessKey` | `null` | Static credentials: set both, or neither to use the AWS default chain. |
| `pathStyle` | `false` | Path-style addressing. |
| `prefix` | `gradle-cache/` | Namespace for the entries. |
| `isPull` | `true` | Read from the cache. |
| `isPush` | Gradle's default | Write to the cache; inherited from Gradle's `AbstractBuildCache`. |
| `maxConnections` | `50` | HTTP connection pool size. |
| `connectionTimeoutMs`, `socketTimeoutMs` | `10000`, `60000` | Connect and socket timeouts. |
| `connectionTimeToLiveMs` | `60000` | Lifetime of a pooled connection. |
| `apiCallTimeoutMs`, `apiCallAttemptTimeoutMs` | `300000`, `120000` | Whole call and single attempt. |
| `requestChecksumCalculation` | `WHEN_SUPPORTED` | Or `WHEN_REQUIRED`. |
| `multipartThresholdBytes` | 16 MiB | Entries of this size or larger use multipart upload; so does any entry too large for one in-memory `PUT` (about 2 GiB). |
| `multipartPartSizeBytes` | 8 MiB | Part size. |
| `maxSizeBytes`, `maxSizeMb` | `null` | Size limit for the prefix; `null` turns eviction off. |
| `lruRefreshAfterMs` | `3600000` | Age after which a hit refreshes `LastModified`. |

## Rules the code enforces

A configuration that breaks one of these fails when Gradle creates the cache service:

- `bucket` must be set and not blank.
- `accessKeyId` and `secretAccessKey` must be set together, and neither may be blank.
- `endpoint`, when set, must be a valid `http://` or `https://` URL.
- `requestChecksumCalculation` must be `WHEN_SUPPORTED` or `WHEN_REQUIRED`.
- `multipartPartSizeBytes` must be at least 5 MiB.
- `multipartThresholdBytes` must be at least `multipartPartSizeBytes`.
- `maxSizeBytes` must be positive when set.

A `maxSizeMb` too large to express in bytes is rejected as soon as it is assigned.

## Sharing a cache

Entries are keyed only by the prefix and the Gradle cache key hash. Two projects that use the
same bucket and prefix share entries; different prefixes are separate namespaces. See
[[Architecture#Design decisions]].

## Permissions

From the README: reads and writes need `s3:GetObject` and `s3:PutObject` on the prefix. Eviction
also needs `s3:ListBucket` and `s3:DeleteObject`. See [[Architecture#Eviction]] for what eviction
does and when a bucket lifecycle rule is the better choice.
