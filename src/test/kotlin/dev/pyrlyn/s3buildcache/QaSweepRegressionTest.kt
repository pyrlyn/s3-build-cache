package dev.pyrlyn.s3buildcache

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.gradle.caching.BuildCacheEntryWriter
import org.gradle.caching.BuildCacheServiceFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.model.UploadPartRequest
import software.amazon.awssdk.services.s3.model.UploadPartResponse
import java.io.OutputStream
import java.nio.file.Path

/** Regression tests for the QA sweep of 2026-12-18. */
class QaSweepRegressionTest {
    private val mib = S3BuildCache.MIB

    private fun config(block: S3BuildCache.() -> Unit = {}) = object : S3BuildCache() {}.apply {
        bucket = "b"
        block()
    }

    private class RecordingDescriber : BuildCacheServiceFactory.Describer {
        val values = mutableMapOf<String, String>()
        override fun type(type: String) = this
        override fun config(name: String, value: String): BuildCacheServiceFactory.Describer {
            values[name] = value
            return this
        }
    }

    private fun create(
        c: S3BuildCache,
        d: BuildCacheServiceFactory.Describer = RecordingDescriber(),
    ) =
        S3BuildCacheServiceFactory().createBuildCacheService(c, d)

    @Test fun maxSizeMbOverflowIsRejected() {
        // 17592186044417 MiB * 1048576 wraps to 1048576 bytes (1 MiB) in two's complement.
        val c = config()
        assertThrows<IllegalArgumentException> { c.maxSizeMb = 17_592_186_044_417L }
        assertThrows<IllegalArgumentException> { c.maxSizeMb = Long.MAX_VALUE }
    }

    @Test fun largestMaxSizeMbThatFitsInBytesIsAccepted() {
        val c = config { maxSizeMb = Long.MAX_VALUE / mib }
        assertEquals((Long.MAX_VALUE / mib) * mib, c.maxSizeBytes)
        val cleared = config { maxSizeMb = 5; maxSizeMb = null }
        assertEquals(null, cleared.maxSizeBytes)
    }

    @Test fun entryLargerThanByteArrayUsesMultipartAboveThreshold(@TempDir tmp: Path) {
        val client = mockk<S3Client>(relaxed = true)
        every { client.createMultipartUpload(any<CreateMultipartUploadRequest>()) } returns
            CreateMultipartUploadResponse.builder().uploadId("u").build()
        every { client.uploadPart(any<UploadPartRequest>(), any<RequestBody>()) } returns
            UploadPartResponse.builder().eTag("e").build()
        val big = Int.MAX_VALUE.toLong() + 1
        val opts = S3CacheOptions(
            multipartThresholdBytes = big + 10,
            multipartPartSizeBytes = 8 * mib,
            multipartChecksums = false,
            tempDir = tmp,
        )
        val w = object : BuildCacheEntryWriter {
            override fun writeTo(output: OutputStream) = output.write(ByteArray(16))
            override fun getInputStream(): java.io.InputStream = ByteArray(16).inputStream()
            override fun getSize() = big
        }
        // OutOfMemoryError is an Error, which JUnit reports as skipped; surface it as a failure.
        val thrown = try {
            S3BuildCacheService(client, "b", "p/", opts).store(key("x"), w)
            null
        } catch (t: Throwable) {
            t
        }
        assertEquals(null, thrown, "store failed: $thrown")
        verify(exactly = 1) { client.createMultipartUpload(any<CreateMultipartUploadRequest>()) }
        verify(exactly = 0) { client.putObject(any<PutObjectRequest>(), any<RequestBody>()) }
    }

    @Test fun blankEndpointFailsWithClearError() {
        val e = assertThrows<IllegalArgumentException> { create(config { endpoint = "" }).close() }
        assertTrue(e.message!!.contains("endpoint"), e.message)
        assertThrows<IllegalArgumentException> { create(config { endpoint = "   " }).close() }
    }

    @Test fun endpointWithoutHttpSchemeFailsWithClearError() {
        val e = assertThrows<IllegalArgumentException> {
            create(config { endpoint = "localhost:9000" }).close()
        }
        assertTrue(e.message!!.contains("http"), e.message)
        assertThrows<IllegalArgumentException> {
            create(config { endpoint = "ftp://localhost:9000" }).close()
        }
        assertThrows<IllegalArgumentException> { create(config { endpoint = "/relative" }).close() }
    }

    @Test fun validHttpAndHttpsEndpointsAreAccepted() {
        create(config { endpoint = "http://127.0.0.1:9000" }).close()
        create(config { endpoint = "https://account.r2.cloudflarestorage.com" }).close()
    }

    @Test fun halfConfiguredStaticCredentialsAreRejected() {
        val onlyId = assertThrows<IllegalArgumentException> {
            create(config { accessKeyId = "id" }).close()
        }
        assertTrue(onlyId.message!!.contains("together"), onlyId.message)
        assertThrows<IllegalArgumentException> {
            create(config { secretAccessKey = "secret" }).close()
        }
    }

    @Test fun blankStaticCredentialsFailWithClearError() {
        assertThrows<IllegalArgumentException> {
            create(config { accessKeyId = ""; secretAccessKey = "secret" }).close()
        }
        assertThrows<IllegalArgumentException> {
            create(config { accessKeyId = "id"; secretAccessKey = " " }).close()
        }
    }

    @Test fun blankBucketIsRejected() {
        assertThrows<IllegalArgumentException> { create(config { bucket = "  " }).close() }
    }

    @Test fun endpointUserInfoIsRedactedInCacheDescription() {
        val d = RecordingDescriber()
        create(config { endpoint = "https://AKIAEXAMPLE:SECRETVALUE@s3.example.com" }, d).close()
        assertEquals("https://***@s3.example.com", d.values["endpoint"])
        val plain = RecordingDescriber()
        create(config { endpoint = "http://127.0.0.1:9000/path" }, plain).close()
        assertEquals("http://127.0.0.1:9000/path", plain.values["endpoint"])
    }
}
