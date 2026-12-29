---
title: Review notes (Dec 27)
tags:
  - s3-build-cache
  - research
---

# Review notes (Dec 27)

Remarks from a review of the whole plugin (service, eviction, factory, options and their tests) at `main` on 2026-12-27. No bugs were found; these are design points worth deciding.

## A pull-only instance writes to the bucket

[S3BuildCacheService.kt](../../src/main/kotlin/dev/pyrlyn/s3buildcache/S3BuildCacheService.kt) line 69 calls `refreshIfStale` on every hit, and `refreshIfStale` (line 74) copies the object onto itself whenever `maxSizeBytes` is set, whatever `isPush` says. The README recommends that only CI pushes (`isPush = System.getenv("CI") != null`), so developer machines are usually pull-only. With eviction configured they still issue `CopyObject` writes; with read-only credentials each stale hit costs one failed request and one warning in the build log.

Suggestion: decide explicitly. Either refresh only when `push` is true (LRU then tracks CI hits only), or keep the behaviour and document in [[Architecture]] and the README that a pull-only instance needs write access for the refresh, or that it should not set `maxSizeBytes`.

## Eviction lists the whole prefix after every store

`store` calls `evictQuietly()` (line 119) after each upload when `maxSizeBytes` is set, and `listAll()` (line 187) pages through every object under the prefix. A build that stores N entries into a cache of M objects makes N × ⌈M/1000⌉ list requests, which grows with the cache and is billed per request on S3.

Suggestion: evict at most once per build (for example from a `BuildService` close hook or after a time interval), or only when the estimated size since the last listing crosses the limit.

## Eviction silently stops if the key format changes

`KEY_HASH` (line 214) accepts only 32 lower-case hex characters, Gradle's current MD5 cache keys. If a Gradle version changes the key hash (for example to a longer digest), `isEntryKey` matches nothing, `listAll()` returns no entries and eviction never deletes anything, with no warning.

Suggestion: log a warning when a listing finds objects under the prefix but none of them matches, or accept the key lengths of the supported hash functions.
