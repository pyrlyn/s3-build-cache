---
title: Remaining work
tags:
  - s3-build-cache
  - reference
---

# Remaining work

As of 2026-12-31, the plugin is feature complete at 0.1.0-rc.2, which is tagged and on GitHub
Packages but not on Maven Central. `main` has fixes that the tag lacks. Build and end-to-end tests
pass on `main`, but the run is red because the `publish` job uploads the same version again.
[roadmap](../roadmap.md) has no approved tasks; this note is the list.

## P1: blocks the release

- [ ] **Stop the publish job from failing on `main`.** GitHub Packages answers 409 Conflict for a
  version that already exists. Done when a push without a version change does not publish it again,
  and CI on `main` is green. Source: [`ci.yml`](../.github/workflows/ci.yml),
  [run 52550368242](https://github.com/pyrlyn/s3-build-cache/actions/runs/52550368242).
- [ ] **Publish a release with the December fixes to Maven Central.** Done when a new version is
  tagged, uploaded and published in the Central Portal, a project can resolve the plugin from Maven
  Central, and README and [[Status]] say so. It contains
  [#12](https://github.com/pyrlyn/s3-build-cache/pull/12),
  [#13](https://github.com/pyrlyn/s3-build-cache/pull/13) and
  [#15](https://github.com/pyrlyn/s3-build-cache/pull/15). Source: [README](../README.md),
  [[Build]].

## P2: planned scope

- [ ] **Decide what a pull-only build may write.** A cache hit can refresh the object's timestamp
  even when `push` is off. Done when the refresh follows `push`, or README and [[Architecture]] say
  that it needs write access. Source: [[2026-12-27-review-notes|review notes (Dec 27)]].
- [ ] **Make eviction cheaper, and visible when it stops.** Every stored entry lists the whole
  prefix, and a change in Gradle's key format would switch eviction off silently. Done when the
  listing runs at most once per build or near the limit, and a warning is logged when no object
  looks like an entry. Source: [[2026-12-27-review-notes|review notes (Dec 27)]], README, "Limits".

## P3: polish

- [ ] **Correct the publish command in the README.** It says that `./gradlew publish` goes to GitHub
  Packages, while [[Build]] warns that it also targets Maven Central. Done when both agree. Source:
  [README](../README.md).
- [ ] **Update `toolchain.md`.** It names Gradle 9.8.2; the wrapper has 9.9.4. Done when they match.
  Source: [toolchain](../toolchain.md).

## In progress

- [#14](https://github.com/pyrlyn/s3-build-cache/pull/14): a SonarCloud workflow. It was written
  before the workflows were generated from `ci/cue`
  ([#17](https://github.com/pyrlyn/s3-build-cache/pull/17)), so it needs a new version or closing.
