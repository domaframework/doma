# Release Operations

## Check before releasing

- Make sure the latest [CI](https://github.com/domaframework/doma/actions/workflows/ci.yml)
  and [Code Scanning](https://github.com/domaframework/doma/actions/workflows/codeql-analysis.yml)
  runs on `master` are green.
- Decide the version to release. The release workflow releases the version in `gradle.properties`
  without `-SNAPSHOT` (e.g. `3.16.2` for `3.16.2-SNAPSHOT`), a patch release.
  If a merged pull request adds a feature (labeled `feat` or `feature`) or breaks compatibility,
  pass a minor or major version to the workflow (see [Dispatch the release workflow](#dispatch-the-release-workflow)).
- Preview the release notes. GitHub generates them from the pull requests merged since the previous
  release, categorized by their labels as [release.yml](.github/release.yml) says
  (replace `X.Y.Z` with the version to release and `W.W.W` with the previous one):

  ```
  $ gh api repos/domaframework/doma/releases/generate-notes -f tag_name=X.Y.Z -f target_commitish=master -f previous_tag_name=W.W.W --jq .body
  ```

  Pull requests without a label go under "Other Changes".
  The [labeler](.github/workflows/labeler.yml) labels pull requests only by branch name
  (`fix/...`, `feat/...`, `docs/...`, etc.; see [labeler.yml](.github/labeler.yml)),
  so pull requests from other branches, such as `claude/...`, have no label.
  Add the missing labels; the notes are generated when the release workflow runs, so they need nothing else.
- Collect the Upgrade Notes. The generated release notes have no Upgrade Notes section; the notes come from
  the pull requests labeled `upgrade-note`, each with an `## Upgrade Notes` section in its description.
  List those merged since the previous release, passing the time it was published
  (`gh release view <previous-version> --repo domaframework/doma --json publishedAt`).
  A date alone, such as `merged:>YYYY-MM-DD`, misses pull requests merged later on the day of the release:

  ```
  $ gh pr list --repo domaframework/doma --state merged --label upgrade-note --search "merged:>YYYY-MM-DDTHH:MM:SSZ" --json number,title,url
  ```

  Read the `## Upgrade Notes` section of each (`gh pr view <number> --repo domaframework/doma --json body --jq .body`).
  Also look through the preview for pull requests that change behavior users may notice but have no
  `upgrade-note` label, and add the label and the section to them.
  The notes go into the release notes when they are published (see [Publish release notes](#publish-release-notes)).
- Run the task validation of [doma-agent-bench](https://github.com/domaframework/doma-agent-bench)
  against a snapshot of `master`. It needs no API key and takes a few minutes. Its reference
  solutions compile and run against the previous release, so a failure points to a change that
  breaks existing code, which the release notes should mention.
  With the benchmark cloned next to this repository:

  ```
  $ ./gradlew :doma-core:publishToMavenLocal :doma-processor:publishToMavenLocal --no-configuration-cache
  $ cd ../doma-agent-bench
  $ ./gradlew -q run --args="validate --doma-version <version>-SNAPSHOT"
  ```

## Dispatch the release workflow

Dispatch the [release workflow](.github/workflows/release.yml) as follows:

```
$ gh api repos/domaframework/doma/actions/workflows/release.yml/dispatches -F ref='master'
```

The workflow releases the version in `gradle.properties` without `-SNAPSHOT`.
To release a different version, such as a minor or major version, pass it explicitly:

```
$ gh api repos/domaframework/doma/actions/workflows/release.yml/dispatches -F ref='master' -F 'inputs[version]=X.Y.Z'
```

The workflow runs the Gradle `release` task, which also runs `build`.
The Gradle daemon runs on JDK 17 as pinned by `gradle/gradle-daemon-jvm.properties`,
because Spotless rejects the pinned google-java-format on JVM 25+.

The `release` task:

- updates the version in `gradle.properties`, `Artifact.java` of `doma-core`, `README.md`, and `docs/conf.py`,
- commits and pushes the release commit and the version tag (e.g. `3.14.1`), and
- commits and pushes the next development version (e.g. `3.14.2-SNAPSHOT`).

Then the workflow creates a draft release for the version tag with the release notes that GitHub generates.

## Build and Publish

(No operation required)

The [ci workflow](.github/workflows/ci.yml) follows the above release workflow,
verifies the tagged commit, and publishes artifacts to [Maven Central](https://repo1.maven.org/).

## Wait for the artifacts to appear on Maven Central

(Optional)

It can take a while for the published artifacts to be synchronized to Maven Central.
The following command waits until the new version of `doma-core` is available
(replace `X.Y.Z` with the released version):

```
$ V=X.Y.Z; until curl -sfI "https://repo1.maven.org/maven2/org/seasar/doma/doma-core/$V/doma-core-$V.pom" > /dev/null; do sleep 60; done; echo "$V is available"
```

The following directories will then contain the new artifacts:

- https://repo1.maven.org/maven2/org/seasar/doma/doma-core/
- https://repo1.maven.org/maven2/org/seasar/doma/doma-mock/
- https://repo1.maven.org/maven2/org/seasar/doma/doma-kotlin/
- https://repo1.maven.org/maven2/org/seasar/doma/doma-processor/
- https://repo1.maven.org/maven2/org/seasar/doma/doma-slf4j/
- https://repo1.maven.org/maven2/org/seasar/doma/doma-template/

## Publish documentation

(No operation required)

The documentation lives in the [docs](docs) directory and is built by
[ReadTheDocs](https://docs.domaframework.org/) according to [.readthedocs.yaml](.readthedocs.yaml).
When the release workflow pushes the version tag, ReadTheDocs activates and builds the new version
and updates `stable` for both the English (`doma`) and Japanese (`doma-japanese`) projects.

Make sure that the new version and `stable` are built and show the new version:

- https://docs.domaframework.org/en/stable/
- https://docs.domaframework.org/ja/stable/

If the new version is not activated, activate it in the ReadTheDocs dashboard
(Versions) of each project.

## Publish release notes

The release workflow creates the draft release once, and nothing overwrites it afterwards.
Add the Upgrade Notes to it and publish it:

1. Write an `## Upgrade Notes` section from the `## Upgrade Notes` sections collected before releasing,
   in the style of the previous release notes, such as
   [3.16.0](https://github.com/domaframework/doma/releases/tag/3.16.0):
   - Start each item with `* `.
   - Put the pull request numbers in parentheses at the end of the first sentence, such as `(#1770)`.
   - Merge the items about the same kind of change, such as changed messages, into one item
     with all their pull request numbers, such as `(#1728, #1733)`.
   - Say what changed, who is affected, and what to do.

   If no pull request is labeled `upgrade-note`, the release notes have no Upgrade Notes section.
2. Put the section above `## What's Changed` in the draft release
   (replace `X.Y.Z` with the released version):

   ```
   $ gh release view X.Y.Z --repo domaframework/doma --json body --jq .body > notes.md
   $ # Add the section at the top of notes.md
   $ gh release edit X.Y.Z --repo domaframework/doma --notes-file notes.md
   ```
3. Open [Releases](https://github.com/domaframework/doma/releases),
   review the draft release, and publish it.

## Announce the release

Announce the release of new version using
[X](https://x.com/domaframework) and
[Zulip](https://domaframework.zulipchat.com).
