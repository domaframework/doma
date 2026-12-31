plugins {
    alias(libs.plugins.kotlin.jvm)
}

description = "doma-kotlin"

dependencies {
    api(project(":doma-core"))
    testImplementation(project(":doma-mock"))
}

tasks.javadoc {
    enabled = false
}

// The Kotlin Gradle plugin resolves Bouncy Castle 1.84 for its publishing validation tasks.
// Upgrade it to a version that fixes CVE-2026-8763 and CVE-2026-13506.
// The configuration is not used during compilation and is not published.
configurations.matching { it.name == "kotlinBouncyCastleConfiguration" }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.bouncycastle") {
            useVersion("1.87")
            because("CVE-2026-8763 and CVE-2026-13506 are fixed in 1.85")
        }
    }
}
