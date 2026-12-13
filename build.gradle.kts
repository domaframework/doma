plugins {
    `java-library`
    alias(libs.plugins.spotless)
    alias(libs.plugins.publish) apply false
    alias(libs.plugins.release) apply false
    alias(libs.plugins.doma.compile)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.errorprone) apply false
}

val javaLangVersion: Int = project.properties["javaLangVersion"].toString().toInt()
val testJavaLangVersion: Int = project.properties["testJavaLangVersion"].toString().toInt()

val modularProjects: List<Project> = subprojects.filter { it.name.startsWith("doma-") }
val integrationTestProjects: List<Project> = subprojects.filter { it.name.startsWith("integration-test-") }

val encoding: String by project
val isReleaseVersion = !version.toString().endsWith("SNAPSHOT")

// Retain a reference to rootProject.libs to make the version catalog accessible within allprojects and subprojects.
// See https://github.com/gradle/gradle/issues/16708
val catalog = libs

data class Replacement(
    val match: String,
    val replace: String,
    val dir: String = ".",
    val file: String,
)

fun replace(replacements: List<Replacement>) {
    replacements.forEach { r ->
        ant.withGroovyBuilder {
            "replaceregexp"(
                buildMap {
                    put("match", r.match)
                    put("replace", r.replace)
                    put("encoding", encoding)
                    put("flags", "g")
                }
            ) {
                "fileset"("dir" to r.dir) {
                    "include"("name" to r.file)
                }
            }
        }
    }
}

fun replaceVersionInArtifact(ver: String) {
    val replacement = Replacement(
        """(private static final String VERSION = ")[^"]*(")""",
        "\\1${ver}\\2",
        file = "**/Artifact.java",
    )
    replace(listOf(replacement))
}

fun replaceVersionInDocs(ver: String) {
    val replacements = listOf(
        // README.md replacements
        Replacement(
            """("org.seasar.doma:doma-(core|kotlin|processor|slf4j|template)?:)[^"]*(")""",
            "\\1${ver}\\3",
            file = "README.md",
        ),
        Replacement(
            """(<doma.version>)[^<]*(</doma.version>)""",
            "\\1${ver}\\2",
            file = "README.md",
        ),
        Replacement(
            """(id\("org.domaframework.doma.compile"\) version ")[^"]*(")""",
            "\\1${catalog.plugins.doma.compile.get().version}\\2",
            file = "README.md",
        ),
        Replacement(
            "(\\|\\s*H2 Database\\s*\\|\\s*)[^\\s]*(\\s*\\|)",
            "\\1${catalog.jdbc.h2.get().version}\\2",
            file = "README.md",
        ),
        Replacement(
            "(\\|\\s*SQLite\\s*\\|\\s*)[^\\s]*(\\s*\\|)",
            "\\1${catalog.jdbc.sqlite.get().version}\\2",
            file = "README.md",
        ),

        // conf.py replacements
        Replacement(
            "('doma_version'\\s*:\\s*')[^']*(')",
            "\\1${ver}\\2",
            dir = "docs",
            file = "conf.py",
        ),
        Replacement(
            "('doma_compile_version'\\s*:\\s*')[^']*(')",
            "\\1${catalog.plugins.doma.compile.get().version}\\2",
            dir = "docs",
            file = "conf.py",
        ),
        Replacement(
            "('doma_codegen_version'\\s*:\\s*')[^']*(')",
            "\\1${catalog.plugins.doma.codegen.get().version}\\2",
            dir = "docs",
            file = "conf.py",
        ),
        Replacement(
            "('eclipse_apt_version'\\s*:\\s*')[^']*(')",
            "\\1${catalog.plugins.eclipse.apt.get().version}\\2",
            dir = "docs",
            file = "conf.py",
        ),
        Replacement(
            "('logback_classic_version'\\s*:\\s*')[^']*(')",
            "\\1${catalog.logback.classic.get().version}\\2",
            dir = "docs",
            file = "conf.py",
        ),
        Replacement(
            "('quarkus_doma_version'\\s*:\\s*')[^']*(')",
            "\\1${catalog.quarkus.doma.get().version}\\2",
            dir = "docs",
            file = "conf.py",
        ),
    )
    replace(replacements)
}

allprojects {
    apply(plugin = "base")
    apply(plugin = catalog.plugins.spotless.get().pluginId)

    repositories {
        mavenCentral()
    }

    spotless {
        val licenseHeaderFile = rootProject.file("spotless/copyright.java")

        lineEndings = com.diffplug.spotless.LineEnding.UNIX
        java {
            googleJavaFormat(catalog.google.java.format.get().version)
            licenseHeaderFile(licenseHeaderFile)
            // google-java-format fails on text block files due to Guava not being in the
            // formatter's classloader in Spotless 8.3.0
            suppressLintsFor {
                setStep("google-java-format")
                setShortCode("java.lang.NoClassDefFoundError")
            }
        }
        // https://github.com/diffplug/spotless/issues/532
        format("javaMisc") {
            target("src/**/package-info.java", "src/**/module-info.java")
            licenseHeaderFile(licenseHeaderFile, "(package|module|\\/\\*\\*)")
        }
        kotlin {
            ktlint(catalog.ktlint.get().version)
            licenseHeaderFile(licenseHeaderFile)
        }
        kotlinGradle {
            ktlint(catalog.ktlint.get().version)
        }
        format("misc") {
            target("*.md", "doma-core/.md")
            leadingTabsToSpaces()
            trimTrailingWhitespace()
            endWithNewline()
        }
    }

    tasks {
        build {
            dependsOn(spotlessApply)
        }
    }
}

subprojects {
    apply(plugin = "java")

    dependencies {
        testImplementation(platform(catalog.junit.bom))
        testImplementation(catalog.junit.jupiter.api)
        testRuntimeOnly(catalog.junit.platform.launcher)
        testRuntimeOnly(catalog.junit.jupiter.engine)
        testRuntimeOnly(catalog.apiguardian)
    }
}

// Code coverage with JaCoCo. It is opt-in, because the agent slows down the tests and may not
// support the newest JDK yet. To create one report from the unit and integration tests, run:
// ./gradlew test testCodeCoverageReport -Pcoverage
// The report is written to build/reports/jacoco/testCodeCoverageReport/html/index.html.
if (providers.gradleProperty("coverage").isPresent) {
    val coveredProjects = modularProjects + integrationTestProjects
    val jacocoVersion = catalog.jacoco.agent.get().version!!

    configure(coveredProjects + rootProject) {
        apply(plugin = "jacoco")
        configure<JacocoPluginExtension> {
            toolVersion = jacocoVersion
        }
    }

    apply(plugin = "jacoco-report-aggregation")

    dependencies {
        coveredProjects.forEach { "jacocoAggregation"(it) }
    }

    tasks.named<JacocoReport>("testCodeCoverageReport") {
        // Report only the classes of Doma itself, not the test entities, the types generated for
        // external domains in the __ package, and the mocks.
        val classes = classDirectories.from.toList()
        classDirectories.setFrom(
            classes.map {
                files(it).asFileTree.matching {
                    exclude("org/seasar/doma/it/**", "__/**", "org/seasar/doma/internal/jdbc/mock/**")
                }
            },
        )
    }
}

// Static analysis with Error Prone. It is opt-in while we try it out. To check the main sources, run:
// ./gradlew compileJava -PerrorProne
// Error Prone runs only on JDK 21 or newer, so the checked tasks compile with a JDK 21 toolchain, or
// the one set with -PerrorProne.javaLangVersion=<version>, and --release 17; the API and the
// bytecode still target Java 17. Test sources and the integration test modules are not checked yet.
// doma-kotlin is left out, because its only Java source is module-info.java.
if (providers.gradleProperty("errorProne").isPresent) {
    val errorProneJavaLangVersion: Int =
        providers.gradleProperty("errorProne.javaLangVersion").map { it.toInt() }.getOrElse(21)
    val errorProneProjects = modularProjects.filter { it.name != "doma-kotlin" }

    configure(errorProneProjects) {
        apply(plugin = catalog.plugins.errorprone.get().pluginId)

        dependencies {
            "errorprone"(catalog.errorprone.core)
        }

        val javaToolchains = the<JavaToolchainService>()

        tasks.withType<JavaCompile>().configureEach {
            val errorProneOptions = (options as ExtensionAware).the<net.ltgt.gradle.errorprone.ErrorProneOptions>()
            if (name != "compileJava") {
                errorProneOptions.enabled.set(false)
                return@configureEach
            }
            javaCompiler.set(
                javaToolchains.compilerFor {
                    languageVersion.set(JavaLanguageVersion.of(errorProneJavaLangVersion))
                },
            )
            options.release.set(javaLangVersion)
            // javac prints only the first 100 warnings by default
            options.compilerArgs.addAll(listOf("-Xmaxwarns", "10000"))
            errorProneOptions.apply {
                disableWarningsInGeneratedCode.set(true)
                // Checks that report deliberate code or style choices of this codebase. See the
                // pull request that introduced Error Prone for the reasons.
                disable(
                    "EffectivelyPrivate",
                    "EqualsGetClass",
                    "JavaUtilDate",
                    "JdkObsolete",
                    "MissingSummary",
                    "NonApiType",
                    "PatternMatchingInstanceof",
                    "ReferenceEquality",
                    "StatementSwitchToExpressionSwitch",
                    "ToStringReturnsNull",
                    "TypeParameterUnusedInFormals",
                    "UnnecessaryParentheses",
                    "VoidUsed",
                )
                // An error by default. The existing `Boolean.TRUE == value` comparisons work, because
                // autoboxing always yields the cached Boolean instances, so report them as warnings
                // until they are replaced.
                warn("BoxedPrimitiveEquality")
            }
        }
    }
}

configure(modularProjects) {
    apply(plugin = "java-library")
    apply(plugin = catalog.plugins.publish.get().pluginId)

    java {
        toolchain.languageVersion.set(JavaLanguageVersion.of(javaLangVersion))
        withJavadocJar()
        withSourcesJar()
    }

    // The plugin reads the credentials and the signing key from the mavenCentralUsername,
    // mavenCentralPassword, signingInMemoryKey, and signingInMemoryKeyPassword properties.
    // publishToMavenCentral uploads a release to the Central Portal without publishing it,
    // and publishAndReleaseToMavenCentral also publishes it. SNAPSHOT versions go to the snapshot repository.
    extensions.configure<com.vanniktech.maven.publish.MavenPublishBaseExtension> {
        // Keep the sources and Javadoc JARs added by the java block above,
        // so that the Gradle module metadata lists them as variants.
        configure(
            com.vanniktech.maven.publish.JavaLibrary(
                javadocJar = com.vanniktech.maven.publish.JavadocJar.None(),
                sourcesJar = com.vanniktech.maven.publish.SourcesJar.None(),
            )
        )
        publishToMavenCentral()
        signAllPublications()
        pom {
            val projectUrl: String by project
            name.set(project.name)
            description.set("DAO Oriented Database Mapping Framework for Java")
            url.set(projectUrl)
            licenses {
                license {
                    name.set("The Apache Software License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                }
            }
            developers {
                developer {
                    id.set("nakamura-to")
                    name.set("Toshihiro Nakamura")
                    email.set("toshihiro.nakamura@gmail.com")
                }
            }
            scm {
                val githubUrl: String by project
                connection.set("scm:git:$githubUrl")
                developerConnection.set("scm:git:$githubUrl")
                url.set(projectUrl)
            }
        }
    }

    tasks {
        val replaceVersionInJava by registering {
            replaceVersionInArtifact(version.toString())
        }

        compileJava {
            dependsOn(replaceVersionInJava)
            options.encoding = encoding
        }

        jar {
            manifest {
                attributes(mapOf("Implementation-Title" to project.name, "Implementation-Version" to archiveVersion))
            }
        }

        javadoc {
            options.encoding = encoding
            (options as StandardJavadocDocletOptions).apply {
                charSet = encoding
                docEncoding = encoding
                use()
                addStringOption("Xdoclint:none", "-quiet")
            }
        }

        compileTestJava {
            options.encoding = encoding
            options.compilerArgs = listOf("-proc:none")
        }

        test {
            maxHeapSize = "1g"
            useJUnitPlatform()
        }

        withType<Sign>().configureEach {
            onlyIf { isReleaseVersion }
        }
    }
}

configure(integrationTestProjects) {
    apply(plugin = "java")
    apply(plugin = catalog.plugins.doma.compile.get().pluginId)

    val sourceSets = the<SourceSetContainer>()
    val testSource = sourceSets.named("test").get()

    dependencies {
        testImplementation(platform(catalog.testcontainers.bom))
        testRuntimeOnly(catalog.jdbc.h2)
        testRuntimeOnly(catalog.jdbc.mysql)
        testRuntimeOnly(catalog.jdbc.oracle)
        testRuntimeOnly(catalog.jdbc.postgresql)
        testRuntimeOnly(catalog.jdbc.sqlite)
        testRuntimeOnly(catalog.jdbc.sqlserver)
        testRuntimeOnly(catalog.testcontainers.mysql)
        testRuntimeOnly(catalog.testcontainers.oracle)
        testRuntimeOnly(catalog.testcontainers.postgresql)
        testRuntimeOnly(catalog.testcontainers.sqlserver)
    }

    java {
        toolchain.languageVersion.set(JavaLanguageVersion.of(testJavaLangVersion))
    }

    tasks {
        withType<JavaCompile> {
            options.encoding = encoding
        }

        compileJava {
            val ap: String by project
            ap.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { "-A$it" }.forEach {
                options.compilerArgs.add(it)
            }
        }

        compileTestJava {
            options.compilerArgs.addAll(listOf("-proc:none"))
        }

        fun Test.prepare(driver: String) {
            val urlKey = "$driver.url"
            val url = project.property(urlKey) ?: throw GradleException("The $urlKey property is not found.")
            this.systemProperty("driver", driver)
            this.systemProperty("url", url)
            maxHeapSize = "1g"
            useJUnitPlatform()
            testClassesDirs = testSource.output.classesDirs
            classpath = testSource.runtimeClasspath
            group = "integration-test"
        }

        test {
            val driver: Any by project
            prepare(driver.toString())
        }

        val h2 by registering(Test::class) {
            prepare("h2")
        }

        val mysql by registering(Test::class) {
            prepare("mysql")
        }

        val mysql8 by registering(Test::class) {
            prepare("mysql8")
        }

        val oracle by registering(Test::class) {
            prepare("oracle")
        }

        val postgresql by registering(Test::class) {
            prepare("postgresql")
        }

        val sqlite by registering(Test::class) {
            prepare("sqlite")
        }

        val sqlserver by registering(Test::class) {
            prepare("sqlserver")
        }

        register("testAll") {
            dependsOn(h2, mysql, mysql8, oracle, postgresql, sqlite, sqlserver)
        }
    }
}

rootProject.apply {
    val releaseVersionProperty: Any? = project.properties["release.releaseVersion"]

    if (releaseVersionProperty != null) {
        apply(plugin = catalog.plugins.release.get().pluginId)

        extensions.configure<net.researchgate.release.ReleaseExtension> {
            newVersionCommitMessage.set("[Gradle Release Plugin] - [skip ci] new version commit: ")
            git {
                requireBranch.set("")
            }
        }

        tasks {
            val replaceVersion by registering {
                doLast {
                    val releaseVersion = releaseVersionProperty.toString()
                    replaceVersionInArtifact(releaseVersion)
                    replaceVersionInDocs(releaseVersion)
                }
            }

            // This task is invoked by the "release" task.
            named("beforeReleaseBuild") {
                dependsOn(replaceVersion)
            }

            // This task is invoked by the "release" task.
            named("updateVersion") {
                doLast {
                    val newVersion = project.properties["version"]?.toString()
                    checkNotNull(newVersion)
                    replaceVersionInArtifact(newVersion)
                }
            }
        }
    }

    // Pin the JVM that runs the Gradle daemon, whatever JAVA_HOME points to.
    // Spotless rejects the pinned google-java-format on JVM 25+, so the daemon must run on Java 17.
    // No toolchain download repositories are configured, so the generated
    // gradle/gradle-daemon-jvm.properties has no download URLs and JDK 17 must be installed locally.
    tasks.updateDaemonJvm {
        languageVersion.set(JavaLanguageVersion.of(javaLangVersion))
        toolchainPlatforms.set(emptySet())
    }
}
