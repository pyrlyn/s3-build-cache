# s3-build-cache — agent instructions

If an `AGENTS.md` or `CLAUDE.md` exists higher in the directory tree, follow it too; on conflict, ask the creator.

- Tasks live in `plan/` (one folder per task id); approved but unplanned work in `roadmap.md`, unapproved ideas in `ideas.md`.
- Tools and packages are listed in `toolchain.md`.
- One Gradle settings plugin: `io.github.pyrlyn.s3-build-cache`.
- Fast checks: `./gradlew build`. Slow checks: `./gradlew e2eTest` (Docker via Colima on macOS).
- Credentials only through environment variables or files outside the repository; never in arguments, logs, task inputs or test fixtures that are committed.
