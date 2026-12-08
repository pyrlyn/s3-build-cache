import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    `java-gradle-plugin`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.maven.publish)
}

// Coordinates and POM metadata come from gradle.properties (GROUP, VERSION_NAME, POM_*).
group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()

repositories { mavenCentral() }

kotlin {
    compilerOptions {
        // Keep the plugin loadable by Gradle 9.x's embedded Kotlin (9.0 ships Kotlin 2.2).
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
        languageVersion.set(KotlinVersion.KOTLIN_2_2)
    }
}

dependencies {
    implementation(platform(libs.awssdk.bom))
    implementation(libs.awssdk.s3) {
        // apache-client (pooled) is used; netty is only needed by the async client.
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    implementation(libs.awssdk.apache)
}

testing {
    suites {
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit)
            dependencies {
                implementation(libs.mockk)
                implementation(gradleTestKit())
            }
        }
        register<JvmTestSuite>("e2eTest") {
            useJUnitJupiter(libs.versions.junit)
            dependencies {
                implementation(project())
                implementation(gradleApi())
                implementation(gradleTestKit())
                implementation(platform(libs.awssdk.bom))
                implementation(libs.awssdk.s3)
                implementation(platform(libs.testcontainers.bom))
                implementation(libs.testcontainers.minio)
                implementation(libs.testcontainers.junit)
            }
        }
    }
}

gradlePlugin {
    testSourceSets(sourceSets["test"], sourceSets["e2eTest"])
    plugins {
        create("s3BuildCache") {
            id = "io.github.pyrlyn.s3-build-cache"
            implementationClass = "dev.pyrlyn.s3buildcache.S3BuildCachePlugin"
        }
    }
}

// E2E runtime and publishing configuration.
allprojects {
    tasks.withType<Test>().matching { it.name == "e2eTest" }.configureEach {
        // Colima exposes Docker on a non-default socket; point Testcontainers at it if present.
        val colima = File(System.getProperty("user.home"), ".colima/default/docker.sock")
        if (System.getenv("DOCKER_HOST") == null && colima.exists()) {
            environment("DOCKER_HOST", "unix://${colima.absolutePath}")
            environment("TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE", "/var/run/docker.sock")
        }
        shouldRunAfter(tasks.named("test"))
    }

    pluginManager.withPlugin("maven-publish") {
        // java-gradle-plugin already creates the pluginMaven and marker publications; configure the repo only.
        extensions.configure<PublishingExtension> {
            repositories {
                maven {
                    name = "GitHubPackages"
                    url = uri("https://maven.pkg.github.com/pyrlyn/s3-build-cache")
                    credentials {
                        username = System.getenv("GITHUB_ACTOR") ?: project.findProperty("gpr.user") as String? ?: ""
                        password = System.getenv("GITHUB_TOKEN") ?: project.findProperty("gpr.key") as String? ?: ""
                    }
                }
            }
        }
    }
}
