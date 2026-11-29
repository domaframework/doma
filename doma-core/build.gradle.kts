plugins {
    `java-test-fixtures`
    alias(libs.plugins.jmh)
    alias(libs.plugins.japicmp)
}

description = "doma-core"

dependencies {
    testImplementation(project(":doma-mock"))
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.jqwik)
}

// The test fixtures hold test helpers shared with other modules, such as MessageArgumentsChecker,
// which doma-processor uses too. Keep them out of the published artifacts.
val javaComponent = components["java"] as AdhocComponentWithVariants
javaComponent.withVariantsFromConfiguration(configurations["testFixturesApiElements"]) { skip() }
javaComponent.withVariantsFromConfiguration(configurations["testFixturesRuntimeElements"]) { skip() }

tasks.named<JavaCompile>("compileTestFixturesJava") {
    val encoding: String by project
    options.encoding = encoding
}

// Property-based tests tagged "exploratory" try many inputs with a new seed each time. `test` leaves
// them out, so that its result never depends on the seed. The "Exploratory Test" workflow runs them
// on a schedule with `./gradlew :doma-core:exploratoryTest`.
tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("exploratory")
    }
}

tasks.register<Test>("exploratoryTest") {
    description = "Runs the property-based tests tagged \"exploratory\" with a new seed each time."
    group = "verification"
    val testSourceSet = project.the<SourceSetContainer>()["test"]
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    maxHeapSize = "1g"
    useJUnitPlatform {
        includeTags("exploratory")
    }
    // Each run uses a new seed, so a previous result says nothing about the next one
    outputs.upToDateWhen { false }
}

// JMH plugin configuration
val jmhIncludes: String? = findProperty("jmh.includes") as String?
val jmhProfile: String = findProperty("jmh.profile") as String? ?: "dev"

jmh {
    jmhVersion.set(libs.jmh.core.get().version) // Use JMH version from libs.versions.toml
    timeUnit.set("ns") // Time unit for results
    resultFormat.set("TEXT") // Result format
    jvmArgs.set(listOf("-Xms2G", "-Xmx2G")) // JVM arguments

    // Profile-based configuration
    when (jmhProfile) {
        "dev", "development" -> {
            // Fast development profile
            iterations.set(1) // Quick measurement
            warmupIterations.set(1) // Minimal warmup
            fork.set(1) // Single fork
            timeOnIteration.set("1s") // 1 second per iteration
        }

        "ci" -> {
            // CI profile - balanced speed vs accuracy
            iterations.set(3) // Moderate measurement
            warmupIterations.set(2) // Light warmup
            fork.set(1) // Single fork for speed
            timeOnIteration.set("3s") // 3 seconds per iteration
        }

        "production", "prod" -> {
            // Production profile - high accuracy
            iterations.set(10) // Thorough measurement
            warmupIterations.set(5) // Proper warmup
            fork.set(3) // Multiple forks for stability
            timeOnIteration.set("10s") // 10 seconds per iteration
        }

        else -> {
            // Default profile (moderate)
            iterations.set(5)
            warmupIterations.set(3)
            fork.set(2)
            timeOnIteration.set("5s")
        }
    }

    // Dynamic filtering support
    if (jmhIncludes != null) {
        includes.set(listOf(jmhIncludes))
    }
}

// Configure JMH task to disable caching and always run
tasks.named("jmh") {
    outputs.upToDateWhen { false }
    doNotTrackState("Benchmarks should always run to get fresh results")
}

// japicmp: compare the API of this build with the previous release, and fail on a binary or
// source incompatible change. Run `./gradlew :doma-core:japicmp` and open
// build/reports/japicmp/doma-core.html. The baseline is the highest release tag (X.Y.Z) below the
// version of this build, so it is 3.15.0 for both 3.15.1-SNAPSHOT and 3.16.0; override it with
// -Pjapicmp.baseline=<version>. It is resolved only when the japicmpBaseline configuration is, so a
// clone without tags can still run other tasks. Tools that resolve every configuration need the
// tags or must skip it; .github/workflows/dependency-submission.yml excludes it.
// To accept an intentional incompatible change, add the changed class to `classExcludes` or the
// changed member to `methodExcludes`/`fieldExcludes` below, with a comment on why, and remove it
// after the next release.
fun parseReleaseVersion(text: String): List<Int>? =
    Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(text)?.groupValues?.drop(1)?.map { it.toInt() }

val releaseVersionComparator =
    Comparator<List<Int>> { a, b -> a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0 }

val japicmpCurrentVersion = version.toString()

val japicmpBaselineVersion: Provider<String> =
    providers.gradleProperty("japicmp.baseline").orElse(
        providers.exec {
            commandLine("git", "tag", "--list")
            isIgnoreExitValue = true
        }.standardOutput.asText.map { tags ->
            val current =
                parseReleaseVersion(japicmpCurrentVersion.removeSuffix("-SNAPSHOT"))
                    ?: error("Cannot parse the version $japicmpCurrentVersion; pass -Pjapicmp.baseline=<version>")
            tags.lineSequence()
                .mapNotNull { tag -> parseReleaseVersion(tag.trim())?.let { tag.trim() to it } }
                .filter { (_, v) -> releaseVersionComparator.compare(v, current) < 0 }
                .maxWithOrNull(compareBy(releaseVersionComparator) { it.second })
                ?.first
                ?: error(
                    "No release tag below $japicmpCurrentVersion for the japicmp baseline; " +
                        "fetch the tags with `git fetch --tags` or pass -Pjapicmp.baseline=<version>",
                )
        },
    )

// Gradle replaces a dependency whose coordinates match a project in this build with that project.
// To get the released jar instead, fetch it from Maven Central under a group that no project uses.
repositories {
    exclusiveContent {
        forRepository {
            ivy {
                name = "japicmpBaseline"
                url = uri("https://repo.maven.apache.org/maven2/")
                patternLayout {
                    artifact("org/seasar/doma/[module]/[revision]/[module]-[revision].[ext]")
                }
                metadataSources {
                    artifact()
                }
            }
        }
        filter {
            includeGroup("japicmp.baseline")
        }
    }
}

val japicmpBaseline: Configuration = configurations.create("japicmpBaseline") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    addProvider(japicmpBaseline.name, japicmpBaselineVersion.map { "japicmp.baseline:doma-core:$it" })
}

tasks.register<me.champeau.gradle.japicmp.JapicmpTask>("japicmp") {
    description = "Compares the API of doma-core with the previous release."
    group = "verification"
    oldClasspath.from(japicmpBaseline)
    newClasspath.from(tasks.jar)
    onlyModified.set(true)
    ignoreMissingClasses.set(true)
    failOnSourceIncompatibility.set(true)
    // Generated code calls classes in these packages too, so a change there can still break
    // code generated by an older doma-processor. The packages are excluded because doma-core and
    // doma-processor are released together and meant to be used at the same version.
    packageExcludes.addAll("org.seasar.doma.internal*", "org.seasar.doma.experimental*")
    // Accepted incompatible changes since the baseline. Clear these after each release.
    classExcludes.set(emptyList())
    methodExcludes.set(emptyList())
    fieldExcludes.set(emptyList())
    htmlOutputFile.set(layout.buildDirectory.file("reports/japicmp/doma-core.html"))
    txtOutputFile.set(layout.buildDirectory.file("reports/japicmp/doma-core.txt"))
}
