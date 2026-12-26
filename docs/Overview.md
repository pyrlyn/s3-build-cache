---
title: Overview
tags:
  - s3-build-cache
  - overview
---

# Overview

`s3-build-cache` is a Gradle settings plugin, `io.github.pyrlyn.s3-build-cache`. It registers a
remote build cache type, `S3BuildCache`, that stores Gradle cache entries as objects in an
S3-compatible store. The README names AWS S3, Cloudflare R2 and MinIO. The client is the AWS SDK
for Java v2 with the Apache HTTP client.

## What it does

- Stores every cache entry as one object whose key is `<prefix><Gradle cache key hash>`. The key
  has no project name or path in it, so projects that use the same bucket and prefix share
  entries.
- Loads an entry with a single `GET`; a 404 is a cache miss. Stores an entry with a single `PUT`,
  or with a multipart upload from 16 MiB (configurable).
- Optionally keeps the total size under a limit by deleting the oldest objects after each store.
  See [[Architecture#Eviction]].
- Reports load and store failures to Gradle as `BuildCacheException`. According to the README,
  Gradle then disables the remote cache for the rest of the build and the build does not fail.

## Who it is for

Gradle builds that want a shared remote build cache in a bucket they already have, without
running a cache server. The usual setup, from the README, is that every build reads and only CI
writes.

## Current state

- The whole plugin is implemented: configuration, client construction, load, store, multipart
  upload and eviction. It is covered by unit tests, a Gradle TestKit test against an in-process
  fake S3 server, and an end-to-end suite against MinIO in Docker. See [[Build#Tests]].
- The version in [gradle.properties](../gradle.properties) is `0.1.0-rc.2`, under the Maven group
  `io.github.pyrlyn`.
- CI publishes to GitHub Packages from `main` and from version tags. A separate workflow uploads
  a signed deployment to Maven Central on a version tag. See [[Build#Publishing]].
- Planned work: [roadmap.md](../roadmap.md) lists nothing approved. [ideas.md](../ideas.md) holds
  one unapproved idea, publishing to the Gradle Plugin Portal.

## Relation to other Pyrlyn projects

The plugin depends on no other Pyrlyn project. Its dependencies are the AWS SDK and the Gradle
API; the logo in [brand/](../brand) follows the Pyrlyn brand.
