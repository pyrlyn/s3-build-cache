package dev.pyrlyn.s3buildcache

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

class GradleCacheIntegrationTest {
    @TempDir lateinit var root: Path

    @Test fun `real Gradle builds share outputs only with matching inputs and prefix`() {
        val server = FakeS3()
        try {
            fun project(name: String, prefix: String, input: String, push: Boolean): Path {
                val dir = root.resolve(name).createDirectories()
                dir.resolve("settings.gradle").writeText("""
                    import dev.pyrlyn.s3buildcache.S3BuildCache
                    plugins { id 'io.github.pyrlyn.s3-build-cache' }
                    rootProject.name = 'fixture'
                    buildCache {
                        local { enabled = false }
                        remote(S3BuildCache) {
                            endpoint = '${server.endpoint}'
                            bucket = 'cache'
                            pathStyle = true
                            prefix = '$prefix'
                            accessKeyId = 'fixture'
                            secretAccessKey = 'fixture'
                            requestChecksumCalculation = 'WHEN_REQUIRED'
                            push = $push
                        }
                    }
                """.trimIndent())
                dir.resolve("build.gradle").writeText("""
                    import org.gradle.api.tasks.*
                    @CacheableTask
                    abstract class Generate extends DefaultTask {
                        @Input abstract Property<String> getValue()
                        @OutputFile abstract RegularFileProperty getOutput()
                        @TaskAction void generate() {
                            output.get().asFile.parentFile.mkdirs()
                            output.get().asFile.text = value.get()
                        }
                    }
                    tasks.register('generate', Generate) {
                        value.set('$input')
                        output.set(layout.buildDirectory.file('result.txt'))
                    }
                """.trimIndent())
                return dir
            }
            fun run(dir: Path) = GradleRunner.create().withProjectDir(dir.toFile())
                .withPluginClasspath().withArguments("generate", "--build-cache", "--stacktrace").build()
            val writer = project("writer", "shared/", "same", true)
            assertEquals(TaskOutcome.SUCCESS, run(writer).task(":generate")?.outcome)
            assertTrue(server.objects.keys.any { it.startsWith("cache/shared/") })
            val count = server.objects.size
            val reader = project("reader", "shared/", "same", false)
            assertEquals(TaskOutcome.FROM_CACHE, run(reader).task(":generate")?.outcome)
            assertEquals("same", reader.resolve("build/result.txt").readText())
            val changed = project("changed", "shared/", "different", false)
            assertEquals(TaskOutcome.SUCCESS, run(changed).task(":generate")?.outcome)
            assertEquals("different", changed.resolve("build/result.txt").readText())
            val isolated = project("isolated", "other/", "same", false)
            assertEquals(TaskOutcome.SUCCESS, run(isolated).task(":generate")?.outcome)
            assertFalse(server.objects.keys.any { it.startsWith("cache/other/") })
            assertEquals(count, server.objects.size)
        } finally {
            server.stop()
        }
    }

    @Test fun `a real Gradle build evicts once, after its last store`() {
        val server = FakeS3()
        try {
            server.objects["cache/shared/notes.txt"] = ByteArray(10)
            fun project(name: String, push: Boolean): Path {
                val dir = root.resolve(name).createDirectories()
                dir.resolve("settings.gradle").writeText("""
                    import dev.pyrlyn.s3buildcache.S3BuildCache
                    plugins { id 'io.github.pyrlyn.s3-build-cache' }
                    rootProject.name = 'fixture'
                    buildCache {
                        local { enabled = false }
                        remote(S3BuildCache) {
                            endpoint = '${server.endpoint}'
                            bucket = 'cache'
                            pathStyle = true
                            prefix = 'shared/'
                            accessKeyId = 'fixture'
                            secretAccessKey = 'fixture'
                            requestChecksumCalculation = 'WHEN_REQUIRED'
                            maxSizeBytes = 1
                            push = $push
                        }
                    }
                """.trimIndent())
                dir.resolve("build.gradle").writeText("""
                    (1..3).each { n ->
                        tasks.register("write${'$'}n", WriteProperties) {
                            destinationFile = layout.buildDirectory.file("out${'$'}{n}.properties")
                            property('n', n)
                            outputs.cacheIf { true }
                        }
                    }
                """.trimIndent())
                return dir
            }
            fun run(dir: Path) = GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath()
                .withArguments("write1", "write2", "write3", "--build-cache", "--stacktrace").build()

            val pushed = run(project("push", true))
            assertEquals(List(3) { TaskOutcome.SUCCESS }, pushed.tasks.map { it.outcome })
            assertEquals(1, server.listRequests.get(), pushed.output)
            // All three entries are over the 1 byte limit; the file that is no cache entry stays.
            assertEquals(setOf("cache/shared/notes.txt"), server.objects.keys.toSet())

            run(project("pull", false))
            assertEquals(1, server.listRequests.get(), "a build that stores nothing must not list")
        } finally {
            server.stop()
        }
    }
}
