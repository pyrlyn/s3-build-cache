---
title: s3-build-cache documentation
tags:
  - s3-build-cache
  - moc
---

# s3-build-cache documentation

A Gradle settings plugin that keeps the remote build cache in an S3-compatible store. This page
is the map of the vault.

## Start here

- [[Overview]]: what the plugin is, who it is for and what state it is in.
- [[Usage]]: applying the plugin, configuring it and the rules the configuration must meet.
- [[remaining-work|Remaining work]]: what is left before and after the release, by priority.

## How it works

- [[Architecture]]: the classes, the load and store paths, eviction and the design decisions.
- [[Modules]]: one section per source file, test suite and auxiliary folder.

## Working on it

- [[Build]]: toolchain, build and test commands, continuous integration and publishing.

## Root files

- [README](../README.md): setup, the full parameter table, provider settings, eviction and
  publishing.
- [toolchain](../toolchain.md): programs and packages the build uses.
- [roadmap](../roadmap.md), [ideas](../ideas.md) and [plan/](../plan): planned work.
- [AGENTS](../AGENTS.md): repository rules, including the documentation rule.
- [brand/README](../brand/README.md): the logo files and how to use them.

## Review notes

- [[2026-12-27-review-notes|Review notes (Dec 27)]]: remarks from the review of Dec 27, 2026.
