# Contributing guide

## Legal

All original contributions to Doma are licensed under
the ASL - [Apache License, version 2.0](https://www.apache.org/licenses/LICENSE-2.0) or later.

## Reporting an issue

This project uses GitHub issues to manage the issues. Open an issue directly in GitHub.

Write the issue in English to share it with many people.

## Before you contribute

To contribute, use GitHub Pull Requests, from your own fork.

## Setup

- Install Git and configure your GitHub access
- Install JDK 17
  - We recommend that you use [SDKMAN](https://sdkman.io/jdks) to get JDKs
  - The Gradle daemon always runs on JDK 17, even when `JAVA_HOME` points to a newer JDK.
    See `gradle/gradle-daemon-jvm.properties`.

### Build

Clone the repository and navigate to the root directory.
Then run the Gradle `build` task:

```bash
$ git clone https://github.com/domaframework/doma.git
$ cd doma
$ ./gradlew build
```

#### Using snapshots

Instead of building Doma from the master branch, you may want to use snapshots.
Snapshots are automatically published when each pull request is merged into the master branch.

##### Gradle configuration

Add the Sonatype snapshot repository to your `build.gradle.kts`:

```kotlin
repositories {
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/")
}
```

Then use the snapshot version (e.g., `3.10.0-SNAPSHOT`):

```kotlin
dependencies {
    implementation("org.seasar.doma:doma-core:3.10.0-SNAPSHOT")
    annotationProcessor("org.seasar.doma:doma-processor:3.10.0-SNAPSHOT")
}
```

##### Maven configuration

Add the repository to your `pom.xml`:

```xml
<repositories>
    <repository>
        <id>sonatype-snapshots</id>
        <url>https://central.sonatype.com/repository/maven-snapshots/</url>
        <snapshots>
            <enabled>true</enabled>
        </snapshots>
    </repository>
</repositories>
```

### IDE - IntelliJ IDEA

Import the root directory as a Gradle project.

### Code Style

We use [spotless](https://github.com/diffplug/spotless) and
[google-java-format](https://github.com/google/google-java-format) for code formatting.

#### Automatic formatting

Code formatting is automatically applied when running the build:

```bash
$ ./gradlew build
```

To only check formatting without building:

```bash
$ ./gradlew spotlessCheck
```

To apply formatting without building:

```bash
$ ./gradlew spotlessApply
```

#### IDE integration

To run google-java-format in your IDE:
- IntelliJ IDEA: Install the [google-java-format plugin](https://plugins.jetbrains.com/plugin/8527-google-java-format)
- Eclipse: Follow instructions at https://github.com/google/google-java-format#eclipse
- VS Code: Install the [Language Support for Java extension](https://marketplace.visualstudio.com/items?itemName=redhat.java)

**Important**: Do not use wildcard imports (e.g., `import java.util.*;`). Always use explicit imports.

### API compatibility

CI fails when a change breaks the binary or source compatibility of doma-core with the previous release.
[japicmp](https://siom79.github.io/japicmp/) runs the check. To run it locally:

```bash
$ ./gradlew :doma-core:japicmp
```

The report is written to `doma-core/build/reports/japicmp/doma-core.html`.
The `org.seasar.doma.internal` and `org.seasar.doma.experimental` packages are not checked.

If the incompatible change is intentional, add the changed class to `classExcludes`,
or the changed member to `methodExcludes` or `fieldExcludes`, in the `japicmp` task of `doma-core/build.gradle.kts`.
Explain the reason in the pull request.

### Code coverage

To create a JaCoCo coverage report from the unit tests and the integration tests, run:

```bash
$ ./gradlew test testCodeCoverageReport -Pcoverage
```

Open `build/reports/jacoco/testCodeCoverageReport/html/index.html` to see the report.
Coverage is opt-in, because the JaCoCo agent slows down the tests.
The integration tests run against H2 unless you pass `-Pdriver=<driver>`.

### Static analysis

To check the main sources of the `doma-*` modules with [Error Prone](https://errorprone.info/), run:

```bash
$ ./gradlew compileJava -PerrorProne
```

The findings are printed as compiler warnings and errors.
Error Prone runs only on JDK 21 or newer, so the checked tasks compile with a JDK 21 toolchain, which must be installed locally.
To use another JDK, such as 25, pass `-PerrorProne.javaLangVersion=25`.
The classes still target Java 17, and the build without `-PerrorProne` does not change.
Error Prone is opt-in while we try it out; the checks it runs are configured in `build.gradle.kts`.

### Documentation

We use [Sphinx](http://sphinx-doc.org) to generate documents.
The generated documents are hosted on ReadTheDocs.

- **Production**: https://doma.readthedocs.io/
- **Latest (master branch)**: https://doma.readthedocs.io/en/latest/

To contribute to documentation, you need [uv](https://docs.astral.sh/uv/getting-started/installation/).
uv installs the Python version in `docs/.python-version` and the dependencies locked in `docs/uv.lock`.
You do not need to install Python or create a virtual environment yourself.

#### Install Sphinx

Navigate to the docs directory and install dependencies:

```bash
$ cd docs
$ uv sync
```

`uv run` also syncs the environment before each command, so you can skip this step.

#### Generate HTML files

Use `sphinx-autobuild` for live-reloading development server:

```bash
$ cd docs
$ uv run sphinx-autobuild . _build/html
```

Visit http://127.0.0.1:8000 to preview your changes. The page automatically reloads when you modify Markdown files.

#### Build documentation

To build HTML documentation without auto-reload:

```bash
$ cd docs
$ uv run make html
```

The generated HTML files will be in `docs/_build/html/`.

#### Translations

Doma documentation supports Japanese translations. To work with translations:

Generate POT files (translation templates):

```bash
$ cd docs
$ uv run sphinx-build -b gettext . _build/gettext
```

Update PO files (translation files):

```bash
$ cd docs
$ uv run sphinx-intl update -p _build/gettext -l ja
```

The Japanese translation files are located in `docs/locale/ja/LC_MESSAGES/`.

#### Documentation guidelines

- Write documentation in English first
- Use clear, concise language
- Include code examples where appropriate
- Test all code examples to ensure they work
- Verify RST syntax and rendering before submitting PRs
- Update the table of contents (`index.rst`) when adding new pages
