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
}
