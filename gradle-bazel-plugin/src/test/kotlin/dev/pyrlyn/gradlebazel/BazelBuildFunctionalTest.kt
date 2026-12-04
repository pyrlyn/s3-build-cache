package dev.pyrlyn.gradlebazel

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Uses a fake `bazel` shell script so the suite needs neither Bazel nor S3. */
class BazelBuildFunctionalTest {
    @TempDir lateinit var dir: File

    private fun setup(extension: String = "", task: String = "assumeHermetic.set(true)", explicitInputs: Boolean = true) {
        val execroot = File(dir, "execroot").apply { mkdirs() }
        File(dir, "fake-bazel").apply {
            writeText(
                """
                #!/bin/sh
                echo "$*" >> "${dir.absolutePath}/calls.log"
                cmd=""; for a in "$@"; do case "${'$'}a" in build|cquery|info|query) cmd="${'$'}a"; break;; esac; done
                case "${'$'}cmd" in
                  info) echo "execution_root: ${execroot.absolutePath}"
                        echo "output_base: ${dir.absolutePath}"
                        echo "install_base: ${dir.absolutePath}/install" ;;
                  build) b="${execroot.absolutePath}/bazel-out/bin"
                         mkdir -p "${'$'}b/lib" "${'$'}b/tree/sub" "${'$'}b/tool.runfiles/_main"
                         cat "${dir.absolutePath}/ws/src/nested/src.kt" > "${'$'}b/lib/lib.jar"
                         echo a > "${'$'}b/tree/a.txt"; echo b > "${'$'}b/tree/sub/b.txt"
                         printf '#!/bin/sh\ncat "${'$'}0.runfiles/_main/data.txt"\n' > "${'$'}b/tool"; chmod +x "${'$'}b/tool"
                         echo "_main/data.txt /abs" > "${'$'}b/tool.runfiles/MANIFEST"
                         rm -f "${'$'}b/tool.runfiles/_main/data.txt"
                         ln -s "${dir.absolutePath}/ws/src/nested/src.kt" "${'$'}b/tool.runfiles/_main/data.txt" ;;
                  cquery) case "$*" in
                            *--output=label*)
                              test ! -f "${dir.absolutePath}/fail-query" || exit 7
                              if test -f "${dir.absolutePath}/source-labels"; then
                                cat "${dir.absolutePath}/source-labels"
                              else
                                echo '//src:nested/src.kt (null)'
                                echo '@@compiler+//:downloaded.jar (null)'
                              fi ;;
                            *) if test -f "${dir.absolutePath}/output-files"; then cat "${dir.absolutePath}/output-files"
                               else echo "bazel-out/bin/lib/lib.jar"; fi ;;
                          esac ;;
                  query) test ! -f "${dir.absolutePath}/fail-metadata" || exit 8
                         echo '//src:BUILD.bazel'; echo '//defs:rules.bzl'; echo '//defs:BUILD.bazel' ;;
                esac
                """.trimIndent() + "\n"
            )
            setExecutable(true)
        }
        File(dir, "ws/src/nested").mkdirs()
        File(dir, "ws/src/nested/src.kt").writeText("v1")
        File(dir, "ws/src/BUILD.bazel").writeText("# build")
        File(dir, "ws/defs").mkdirs()
        File(dir, "ws/defs/rules.bzl").writeText("# extension")
        File(dir, "ws/defs/BUILD.bazel").writeText("# definitions")
        File(dir, "ws/MODULE.bazel").writeText("module(name = \"t\")")
        File(dir, "install").mkdirs()
        File(dir, "settings.gradle.kts").writeText(
            "rootProject.name = \"t\"\nbuildCache { local { directory = file(\"${File(dir, "gradle-cache").absolutePath}\") } }"
        )
        File(dir, "build.gradle.kts").writeText(
            """
            import dev.pyrlyn.gradlebazel.BazelBuild
            plugins { id("io.github.pyrlyn.gradle-bazel") }
            bazel {
                workspaceDirectory.set(layout.projectDirectory.dir("ws"))
                executable.set("${File(dir, "fake-bazel").absolutePath}")
                $extension
            }
            val lib = tasks.register<BazelBuild>("bazelLib") {
                targets.add("//lib:lib")
                outputNames.put("//lib:lib", "lib.jar")
                buildArgs.add("-c"); buildArgs.add("opt")
                outputGroups.add(providers.gradleProperty("og").orElse("default"))
                startupArgs.add(providers.gradleProperty("startup").orElse("--host_jvm_args=-Xmx1g"))
                outputUserRoot.set(providers.gradleProperty("root").orElse("/tmp/root-a"))
                ${if (explicitInputs) "inputFiles.from(layout.projectDirectory.dir(\"ws/src\"))" else ""}
                $task
            }
            configurations.consumable("bazelJars")
            artifacts.add("bazelJars", lib.map { it.outputDirectory.file("lib.jar") }) { builtBy(lib) }
            """.trimIndent()
        )
    }

    private fun run(vararg args: String) = GradleRunner.create().withProjectDir(dir).withPluginClasspath()
        .withArguments(*args, "--stacktrace")

    private fun outcome(vararg args: String) = run("bazelLib", *args).build().task(":bazelLib")!!.outcome
    private val calls get() = File(dir, "calls.log").readText()

    @Test fun `forwards args, exports artifact, up to date, reruns on nested input and config changes`() {
        setup("remoteCacheUrl.set(\"http://127.0.0.1:1\")")
        assertEquals(TaskOutcome.SUCCESS, outcome())
        val out = File(dir, "build/bazel/bazelLib/lib.jar")
        assertEquals("v1", out.readText())
        assertTrue(calls.contains("--output_user_root=/tmp/root-a --host_jvm_args=-Xmx1g build -c opt --output_groups=default " +
            "--remote_cache=http://127.0.0.1:1 --noremote_upload_local_results -- //lib:lib"), calls)
        assertTrue(calls.contains("cquery -c opt --output_groups=default --output=files -- //lib:lib"), calls)

        assertEquals(TaskOutcome.UP_TO_DATE, outcome())
        assertEquals(TaskOutcome.UP_TO_DATE, outcome("-Proot=/tmp/root-b"), "output_user_root is normalized out")
        assertEquals(TaskOutcome.SUCCESS, outcome("-Pstartup=--host_jvm_args=-Xmx2g"), "startup args are fingerprinted")
        assertEquals(TaskOutcome.SUCCESS, outcome("-Pog=other"), "output groups are fingerprinted")
        assertEquals(TaskOutcome.SUCCESS, outcome())

        File(dir, "ws/src/nested/src.kt").writeText("v2")
        assertEquals(TaskOutcome.SUCCESS, outcome(), "nested file content is fingerprinted")
        assertEquals("v2", out.readText())
        File(dir, "ws/MODULE.bazel").writeText("module(name = \"t2\")")
        assertEquals(TaskOutcome.SUCCESS, outcome(), "workspace config files are fingerprinted")
    }

    @Test fun `automatic sources and loaded definitions invalidate but unrelated files do not`() {
        setup(explicitInputs = false)
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        assertEquals(TaskOutcome.UP_TO_DATE, outcome("--build-cache"))
        File(dir, "ws/src/unrelated.kt").writeText("not a dependency")
        assertEquals(TaskOutcome.UP_TO_DATE, outcome())
        File(dir, "ws/src/nested/src.kt").writeText("auto-v2")
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        assertEquals("auto-v2", File(dir, "build/bazel/bazelLib/lib.jar").readText())
        File(dir, "build").deleteRecursively()
        assertEquals(TaskOutcome.FROM_CACHE, outcome("--build-cache"))
        assertEquals("auto-v2", File(dir, "build/bazel/bazelLib/lib.jar").readText())
        for (path in listOf("src/BUILD.bazel", "defs/rules.bzl", "defs/BUILD.bazel")) {
            File(dir, "ws/$path").appendText("\n# changed")
            assertEquals(TaskOutcome.SUCCESS, outcome(), path)
        }
        assertTrue(calls.contains("cquery -c opt --output_groups=default --output=label -- kind("), calls)
        assertTrue(calls.contains("query --output=label -- buildfiles(deps("), calls)
    }

    @Test fun `discovered relative paths participate in the cache key`() {
        setup(explicitInputs = false)
        File(dir, "ws/other").mkdirs()
        File(dir, "ws/other/src.kt").writeText("v1")
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        File(dir, "source-labels").writeText("//other:src.kt (null)")
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"), "same basename and content, different path")
    }

    @Test fun `equal basenames retain their path and content association`() {
        setup(explicitInputs = false)
        File(dir, "ws/other").mkdirs()
        File(dir, "ws/other/src.kt").writeText("v2")
        File(dir, "source-labels").writeText("//src:nested/src.kt (null)\n//other:src.kt (null)")
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        File(dir, "ws/src/nested/src.kt").writeText("v2")
        File(dir, "ws/other/src.kt").writeText("v1")
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        assertEquals("v2", File(dir, "build/bazel/bazelLib/lib.jar").readText())
    }

    @Test fun `explicit inputs remain additive and discovery can be disabled`() {
        setup(task = "discoverSourceInputs.set(false)")
        assertEquals(TaskOutcome.SUCCESS, outcome())
        assertEquals(TaskOutcome.UP_TO_DATE, outcome())
        File(dir, "ws/src/nested/src.kt").writeText("explicit-v2")
        assertEquals(TaskOutcome.SUCCESS, outcome())
        assertFalse(calls.contains("--output=label"), calls)
        setup(task = "inputFiles.from(layout.projectDirectory.file(\"extra.txt\"))", explicitInputs = false)
        File(dir, "extra.txt").writeText("first")
        assertEquals(TaskOutcome.SUCCESS, outcome())
        File(dir, "extra.txt").writeText("second")
        assertEquals(TaskOutcome.SUCCESS, outcome())
    }

    @Test fun `failed discovery never reuses up to date output or build cache`() {
        setup(explicitInputs = false)
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        for (marker in listOf("fail-query", "fail-metadata")) {
            val file = File(dir, marker).apply { writeText("fail") }
            val result = run("bazelLib", "--build-cache").buildAndFail()
            assertTrue(result.output.contains("refusing an incomplete input snapshot"), result.output)
            assertEquals(1, calls.lines().count { " build " in it })
            file.delete()
        }
    }

    @Test fun `invalid and escaping discovered inputs fail closed`() {
        setup(explicitInputs = false)
        for (label in listOf("//src:../../outside", "//src:missing.kt", "nonsense")) {
            File(dir, "source-labels").writeText(label)
            val result = run("bazelLib").buildAndFail()
            assertTrue(result.output.contains("refusing an incomplete input snapshot"), result.output)
        }
        assertFalse(calls.lines().any { " build " in it })
    }

    @Test fun `remote cache identity and upload mode are fingerprinted`() {
        setup("""
            remoteCacheUrl.set(providers.gradleProperty("url").orElse("http://127.0.0.1:1"))
            remoteUpload.set(providers.gradleProperty("upload").map { it.toBoolean() }.orElse(false))
        """.trimIndent())
        assertEquals(TaskOutcome.SUCCESS, outcome())
        assertEquals(TaskOutcome.UP_TO_DATE, outcome())
        assertEquals(TaskOutcome.SUCCESS, outcome("-Purl=http://127.0.0.1:2"))
        assertEquals(TaskOutcome.SUCCESS, outcome("-Purl=http://127.0.0.1:2", "-Pupload=true"))
        assertTrue(calls.lines().last { it.contains(" build ") }.let { "--remote_cache=http://127.0.0.1:2" in it && "noremote_upload" !in it })
    }

    @Test fun `hermetic task is restored from Gradle build cache`() {
        setup()
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
        File(dir, "build").deleteRecursively()
        assertEquals(TaskOutcome.FROM_CACHE, outcome("--build-cache"))
    }

    @Test fun `non-hermetic task is never cached and runs without remote cache`() {
        setup("remoteCacheUrl.set(\"http://127.0.0.1:1\")", task = "")
        val r = run("bazelLib", "--build-cache").build()
        assertEquals(TaskOutcome.SUCCESS, r.task(":bazelLib")!!.outcome)
        assertTrue(r.output.contains("assumeHermetic=false, Bazel remote cache disabled"), r.output)
        assertFalse(calls.contains("remote_cache"), calls)
        File(dir, "build").deleteRecursively()
        assertEquals(TaskOutcome.SUCCESS, outcome("--build-cache"))
    }

    @Test fun `configuration cache is stored, reused, and still rediscovers inputs`() {
        setup(explicitInputs = false)
        val first = run("bazelLib", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, first.task(":bazelLib")!!.outcome)
        assertTrue(first.output.contains("Configuration cache entry stored"), first.output)
        val second = run("bazelLib", "--configuration-cache").build()
        assertTrue(second.output.contains("Configuration cache entry reused"), second.output)
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":bazelLib")!!.outcome)
        File(dir, "ws/src/nested/src.kt").writeText("cc-v2")
        val third = run("bazelLib", "--configuration-cache").build()
        assertTrue(third.output.contains("Configuration cache entry reused"), third.output)
        assertEquals(TaskOutcome.SUCCESS, third.task(":bazelLib")!!.outcome, "sources are rediscovered on a reused entry")
        assertEquals("cc-v2", File(dir, "build/bazel/bazelLib/lib.jar").readText())
    }

    @Test fun `managed bazel-remote configuration is configuration cache compatible`() {
        setup("bazelRemote { enabled.set(true); executable.set(\"/nonexistent/bazel-remote\"); s3Bucket.set(\"b\"); s3Endpoint.set(\"h:9000\") }",
            task = "")
        val r = run("bazelLib", "--configuration-cache").build()
        assertTrue(r.output.contains("Configuration cache entry stored"), r.output)
        assertTrue(r.output.contains("assumeHermetic=false, Bazel remote cache disabled"), r.output)
    }

    @Test fun `tree artifacts are exported as directories`() {
        setup()
        File(dir, "output-files").writeText("bazel-out/bin/tree")
        assertEquals(TaskOutcome.SUCCESS, outcome())
        assertEquals("a", File(dir, "build/bazel/bazelLib/lib.jar/a.txt").readText().trim(), "renamed tree")
        assertEquals("b", File(dir, "build/bazel/bazelLib/lib.jar/sub/b.txt").readText().trim())
    }

    @Test fun `runfiles are copied on request and the executable runs from the output`() {
        setup(task = "assumeHermetic.set(true); includeRunfiles.set(providers.gradleProperty(\"rf\").map { it.toBoolean() }.orElse(true)); outputNames.empty()")
        File(dir, "output-files").writeText("bazel-out/bin/tool")
        assertEquals(TaskOutcome.SUCCESS, outcome())
        val tool = File(dir, "build/bazel/bazelLib/tool")
        assertFalse(File(dir, "build/bazel/bazelLib/tool.runfiles/MANIFEST").exists())
        assertFalse(java.nio.file.Files.isSymbolicLink(File(dir, "build/bazel/bazelLib/tool.runfiles/_main/data.txt").toPath()))
        val p = ProcessBuilder(tool.absolutePath).redirectErrorStream(true).start()
        assertEquals("v1", p.inputStream.bufferedReader().readText().trim())
        assertEquals(0, p.waitFor())
        assertEquals(TaskOutcome.SUCCESS, outcome("-Prf=false"), "includeRunfiles is fingerprinted")
        assertFalse(File(dir, "build/bazel/bazelLib/tool.runfiles").exists())

        File(dir, "output-files").writeText("bazel-out/bin/lib/lib.jar")
        assertTrue(run("bazelLib").buildAndFail().output.contains("has no runfiles tree"))
    }

    @Test fun `outputs resolving outside the workspace and output base are refused`() {
        setup()
        val outside = File(dir.parentFile, "outside-${dir.name}.txt").apply { writeText("secret") }
        try {
            File(dir, "execroot").mkdirs()
            java.nio.file.Files.createSymbolicLink(File(dir, "execroot/leak").toPath(), outside.toPath())
            File(dir, "output-files").writeText("leak")
            assertTrue(run("bazelLib").buildAndFail().output.contains("resolves outside the Bazel workspace"))
        } finally { outside.delete() }
    }

    @Test fun `invalid configs fail with clear messages`() {
        setup("remoteCacheUrl.set(\"s3://bucket/prefix\")")
        assertTrue(run("bazelLib").buildAndFail().output.contains("Bazel cannot talk to s3:// directly"))
        setup(task = "assumeHermetic.set(true); buildArgs.add(\"--remote_cache=http://x\")")
        assertTrue(run("bazelLib").buildAndFail().output.contains("buildArgs must not contain"))
        setup("remoteCacheUrl.set(\"http://x\"); bazelRemote { enabled.set(true); s3Bucket.set(\"b\"); s3Endpoint.set(\"h\") }")
        assertTrue(run("bazelLib").buildAndFail().output.contains("not both"))
        setup("bazelRemote { enabled.set(true); s3Bucket.set(\"b\"); s3Endpoint.set(\"h\"); authMethod.set(\"anonymous\") }")
        assertTrue(run("bazelLib").buildAndFail().output.contains("authMethod must be one of"))
    }
}
