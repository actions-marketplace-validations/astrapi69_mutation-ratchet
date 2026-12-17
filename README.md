# mutation-ratchet

[![Maven Central core](https://img.shields.io/maven-central/v/io.github.astrapi69/mutation-ratchet-core?label=Maven%20Central%20core)](https://central.sonatype.com/artifact/io.github.astrapi69/mutation-ratchet-core)
[![Maven Central Maven plugin](https://img.shields.io/maven-central/v/io.github.astrapi69/mutation-ratchet-maven-plugin?label=Maven%20Central%20Maven%20plugin)](https://central.sonatype.com/artifact/io.github.astrapi69/mutation-ratchet-maven-plugin)
[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/io.github.astrapi69.mutation-ratchet?label=Gradle%20Plugin%20Portal)](https://plugins.gradle.org/plugin/io.github.astrapi69.mutation-ratchet)

A ratchet for mutation testing with [PIT](https://pitest.org): a check that fails when the mutants a run detects are not
the mutants of the last accepted run. The accepted state is a plain text file in the repository, one line per detected
mutant, so every change to it shows in the diff of a pull request.

## From the book

This tool grew out of the book [*Mutation Testing in der Praxis: Testqualität messen mit Java und
PIT*](https://mybook.to/mutation-testing-i-p-e) by Asterios Raptis, published in English as [*Mutation Testing in
Practice: Measuring Test Quality with Java and PIT*](https://mybook.to/mutation-testing-i-p).

Chapter 8 of the book ("CI Integration" in the English edition, "CI-Integration" in the German one) sets the thresholds
of PIT's Maven plugin, which compare a run with a fixed number, against a ratchet, which compares it with a list: the
mutants the last accepted run detected. The rule is then: what was detected before has to stay detected. In the words of
the English edition: "The threshold says “87 is less than 95.” The ratchet says which two mutants were still dying
yesterday."

The book's companion project [mutantenjagd](https://github.com/astrapi69/mutantenjagd) built the ratchet as a script
and measured it in three cases: a test class deleted, a test weakened, new tested code added. The chapter prints the
outputs of the first and the last case.

This repository takes that script over. Its comparison is the one the book describes. Three things changed: the call
its messages print for a rewrite is `mutation-ratchet.py update <mutations.xml> <file>` instead of the companion
project's script path, the file it writes names this repository in its header, and a baseline file that is not UTF-8
ends with exit code 2 instead of a traceback. Tests pin all three. The four PIT reports under `tests/fixtures/` are byte
for byte the reports of one measurement run of the companion project for chapter 8; the two `.baseline.txt` files there
are checked by hand: the detected mutants of two of those reports, as the tests expect them.

The book shows the ratchet in one project. This repository makes it a tool for any project that runs PIT with the XML
report: as a GitHub Action, as a Maven plugin, as a Gradle plugin, and as the Java library the two plugins call.

## Quickstart

Three steps to make every change to the detected mutants visible in a pull request:

1. **Generate the initial baseline.** Run PIT with the XML report, then write the baseline file:

   ```sh
   mvn -B test-compile org.pitest:pitest-maven:mutationCoverage -DoutputFormats=HTML,XML
   mvn mutation-ratchet:update
   ```

   Commit the written `mutation-baseline.txt`. The comment at the head of the file names the call that rewrites it.

2. **Enforce the check in CI.** Add the check so every pull request is compared against the accepted baseline. With the
   GitHub Action:

   ```yaml
   - name: Mutation testing with PIT
     run: mvn -B test-compile org.pitest:pitest-maven:mutationCoverage -DoutputFormats=HTML,XML

   - name: Mutation ratchet
     uses: astrapi69/mutation-ratchet@73b13e8e7999ef593ebf4256f7496010f63b0521 # v1.3.0
     with:
       report: target/pit-reports/mutations.xml
       baseline: mutation-baseline.txt
   ```

   Or with the Maven plugin, the Gradle plugin, or the script: each reads the same baseline file and writes the same
   lines.

3. **Update the baseline intentionally.** When `check` finds a difference and it is the intended state (a test was
   weakened, code was deleted, or new code was added), run `update` and commit the rewritten file:

   ```sh
   mvn mutation-ratchet:update
   ```

   The new lines stand in the pull request's diff, so every accepted change to the detected mutants is reviewed.

## Typical pull request scenarios

| What changed | What `check` reports | What to do |
|---|---|---|
| A test was weakened and no longer kills a mutant | `no longer detected` | Fix the test, or accept the regression and run `update` |
| Code was deleted and its mutants left the report | `gone from the report` | Accept the deletion and run `update` |
| New tested code adds mutants | `new and detected` | Accept the new mutants and run `update` |
| A lambda was inserted or removed before others, or javac moved from JDK 23 to 24 | `gone from the report` and `new and detected` for the same mutants under new `lambda$` names, and `no longer detected` where an old name now belongs to a lambda whose mutant is not detected | See which lambdas were renamed, then run `update`; see [The baseline file](#the-baseline-file) |

With `strictness: lenient`, `check` fails only on `no longer detected`; `gone from the report` and `new and detected`
are reported as information but do not fail the check. That is useful during legitimate refactorings and deletions.

## The ratchet as a guardrail for AI-assisted coding

When an AI writes or changes code, it can also add or remove mutants without meaning to. The ratchet is a deterministic
guardrail: `check` fails whenever the detected mutants of a run are not the lines of the baseline file, so an
AI-assisted change that silently weakens tests or removes covered code shows up in the pull request before it is merged.
Run PIT, run the ratchet, review the diff.

## Usage as a GitHub Action

The action is listed on the [GitHub Marketplace](https://github.com/marketplace/actions/mutation-ratchet). Run PIT with
the output format XML, then the action:

```yaml
- name: Mutation testing with PIT
  run: mvn -B test-compile org.pitest:pitest-maven:mutationCoverage -DoutputFormats=HTML,XML

- name: Mutation ratchet
  uses: astrapi69/mutation-ratchet@73b13e8e7999ef593ebf4256f7496010f63b0521 # v1.3.0
  with:
    report: target/pit-reports/mutations.xml
    baseline: mutation-baseline.txt
```

With Gradle and the [gradle-pitest-plugin](https://github.com/szpak/gradle-pitest-plugin), set
`outputFormats = ['HTML', 'XML']` and `timestampedReports = false` in the `pitest` block and use
`report: build/reports/pitest/mutations.xml`.

| Input | Default | Meaning |
| --- | --- | --- |
| `report` | (required) | PIT's `mutations.xml` |
| `baseline` | `mutation-baseline.txt` | the file with the detected mutants of the last accepted run |
| `mode` | `check` | `check` compares, `update` rewrites the file from the report |
| `artifact-name` | `mutation-baseline` | the name of the uploaded artifact: when `check` finds a difference, the file as the run would write it; with `update`, the file it wrote. Empty for no upload |
| `strictness` | `strict` | `strict` (default) fails on every difference; `lenient` fails only on a mutant that is no longer detected and reports deletions (`gone from the report`) and newly detected mutants (`new and detected`) as information |

The output `exit-code` is 0 (no difference, or the file written), 1 (`check` found a difference) or 2 (the ratchet
could not do its work: the report is missing, cannot be parsed or holds no mutants, the baseline file cannot be read or
written, or the mode is wrong). The action fails on 1 and 2. With `strictness: lenient`, exit code 1 means only that a
previously detected mutant survives as a regression; code that was deleted or newly covered does not fail the check.

The action runs `python3` with the standard library only. Its tests run on `ubuntu-latest` (an Ubuntu 26.04 image with
Python 3.14 in December 2026); other runners are not tested yet.

Pin the action to a full-length commit SHA, or lock it in a workflow dependency lockfile: GitHub's
[secure use reference](https://docs.github.com/en/actions/reference/security/secure-use) names the lockfile as the
strongest protection and SHA pinning for repositories that cannot adopt one. Releases get fixed tags only
([`v1.0.0`](https://github.com/astrapi69/mutation-ratchet/releases/tag/v1.0.0),
[`v1.1.0`](https://github.com/astrapi69/mutation-ratchet/releases/tag/v1.1.0), ...); no tag is ever moved, so there is
no `v1`.

## Usage as a Maven plugin

From version 1.1.0, on Maven Central. Name the plugin in the POM:

```xml
<plugin>
  <groupId>io.github.astrapi69</groupId>
  <artifactId>mutation-ratchet-maven-plugin</artifactId>
  <version>1.3.0</version>
</plugin>
```

Run PIT with the output format XML, then the goal `check`:

```sh
mvn -B test-compile org.pitest:pitest-maven:mutationCoverage -DoutputFormats=HTML,XML
mvn -B mutation-ratchet:check
```

| Goal | What it does |
| --- | --- |
| `mutation-ratchet:check` | compares the report with the baseline file and fails the build on a difference; never writes |
| `mutation-ratchet:update` | rewrites the baseline file from the report; bound to no phase, a person calls it |

| Parameter | Property | Default |
| --- | --- | --- |
| `report` | `mutationRatchet.report` | `${project.build.directory}/pit-reports/mutations.xml` |
| `baseline` | `mutationRatchet.baseline` | `${project.basedir}/mutation-baseline.txt` |
| `strictness` | `mutationRatchet.strictness` | `strict` (fails on every difference; `lenient` fails only on a mutant that is no longer detected) |

The default of `report` is where `pitest-maven` 1.30.2 writes it when its `reportsDirectory` is not set and its
`timestampedReports` is left at false.

To make the check a part of the build, give the plugin an execution with the goal `check`:

```xml
<executions>
  <execution>
    <goals>
      <goal>check</goal>
    </goals>
  </execution>
</executions>
```

It then runs in the phase `verify`, which is also the default phase of PIT's goal `mutationCoverage`. Maven runs the
plugins bound to one phase in the order of the POM (since Maven 3.0.3,
[MNG-2258](https://issues.apache.org/jira/browse/MNG-2258)), so the ratchet stands below PIT's plugin there. In a build
of several modules, the report and the baseline file are those of each module that names the plugin.

Each module resolves its own `report` and `baseline` relative to its own POM, so different modules can use different
places. A module that does not name the plugin is left alone:

```xml
<modules>
  <module>app</module>
  <module>lib</module>
</modules>
```

The plugin does not run PIT and sets nothing up for it: the POM configures PIT as the project needs it. The tests of
the ratchet plugin run it with Maven 3.9.16 and 3.10.3 on Java 25, on reports PIT wrote before; the classes are
compiled for Java 11, as PIT 1.30.2 itself is.

### A multi-module Maven build

```xml
<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>example</groupId>
  <artifactId>consumer</artifactId>
  <version>1</version>
  <packaging>pom</packaging>
  <modules>
    <module>app</module>
    <module>lib</module>
  </modules>
</project>
```

Every module that names the plugin has its own `report` and `baseline`:

```xml
<!-- app/pom.xml: the default place -->
<plugin>
  <groupId>io.github.astrapi69</groupId>
  <artifactId>mutation-ratchet-maven-plugin</artifactId>
  <version>1.3.0</version>
  <configuration>
    <report>target/pit-reports/mutations.xml</report>
    <baseline>mutation-baseline.txt</baseline>
  </configuration>
</plugin>
```

```xml
<!-- lib/pom.xml: a custom place -->
<plugin>
  <groupId>io.github.astrapi69</groupId>
  <artifactId>mutation-ratchet-maven-plugin</artifactId>
  <version>1.3.0</version>
  <configuration>
    <report>custom-pit/mutations.xml</report>
    <baseline>config/ratchet/detected-mutants.txt</baseline>
  </configuration>
</plugin>
```

`mvn verify` started at the root runs the check of every module that names the plugin, each against its own files.
Maven stops at the first module whose check fails and skips the modules after it, as it does for any failure.
With `mvn --fail-at-end verify` every module that does not depend on a failing one runs its check, and the build
fails at the end with each failure; Maven skips the modules that depend on a failing one.

## Usage as a Gradle plugin

From version 1.1.0, at the Gradle Plugin Portal. Apply the plugin beside the one that runs PIT, here the
[gradle-pitest-plugin](https://github.com/szpak/gradle-pitest-plugin), and let PIT write the XML report to a fixed
place:

```groovy
plugins {
    id 'java'
    id 'info.solidsoft.pitest' version '1.19.0'
    id 'io.github.astrapi69.mutation-ratchet' version '1.3.0'
}

pitest {
    outputFormats = ['XML', 'HTML']
    timestampedReports = false
}
```

```sh
./gradlew pitest mutationRatchetCheck
```

The `pitest` block shows what the ratchet needs of PIT, the XML report in a directory without a time stamp, and keeps
PIT's HTML report beside it. What PIT needs of the project, such as `targetClasses`
or `junit5PluginVersion`, is described in the README of the gradle-pitest-plugin.

| Task | What it does |
| --- | --- |
| `mutationRatchetCheck` | compares the report with the baseline file and fails the build on a difference; never writes |
| `mutationRatchetUpdate` | rewrites the baseline file from the report |

Both are listed in the group `verification`. Unless set, the report is `build/reports/pitest/mutations.xml` and the
baseline file is `mutation-baseline.txt` in the directory of the project. The check runs with `strictness = strict`
unless set otherwise: `strict` fails on every difference; `lenient` fails only on a mutant that is no longer detected.
Other places are named in the build script:

```groovy
mutationRatchet {
    report = layout.projectDirectory.file('pit/mutations.xml')
    baseline = file('config/ratchet/detected-mutants.txt')
    strictness = 'lenient'   // optional, default 'strict'
}
```

The plugin does not run PIT and does not need the plugin that does: neither task depends on a run of PIT, so a check
can read the report of a run that is over. When a task named `pitest` of the same project is in the same call, both
tasks run after it, whatever the order on the command line. Both run on every call and work with the configuration
cache.

### A multi-module Gradle build

Every subproject that applies the plugin has its own `report` and `baseline`, set in its own `build.gradle`:

```groovy
settings.gradle
rootProject.name = 'consumer'
include 'app'
include 'lib'

app/build.gradle
plugins {
    id 'io.github.astrapi69.mutation-ratchet' version '1.3.0'
}
mutationRatchet {
    report = layout.projectDirectory.file('pit/mutations.xml')
    baseline = file('config/ratchet/detected-mutants.txt')
}

lib/build.gradle
plugins {
    id 'io.github.astrapi69.mutation-ratchet' version '1.3.0'
}
mutationRatchet {
    report = layout.projectDirectory.file('custom-pit/mutations.xml')
    baseline = file('config/ratchet/detected-mutants.txt')
}
```

`./gradlew :app:mutationRatchetCheck :lib:mutationRatchetCheck` runs the check of both subprojects, each against its
own report and its own baseline file. Gradle stops at the first task that fails and does not start the tasks after
it; with `--continue` every subproject runs its check, and the build fails at the end.

A subproject that does not apply the plugin is left alone.

Its tests run it with Gradle 8.14.4 and 9.9.4 on Java 25, on reports PIT wrote before and with a stand-in for the task
`pitest`; the classes are compiled for Java 11.

Both plugins call one library, `io.github.astrapi69:mutation-ratchet-core` on Maven Central, from version 1.1.0. It
has no dependency but the JDK and is compiled for Java 11, so another build tool can call it as they do:

```java
MutationRatchet ratchet = new MutationRatchet(
    file -> "my-tool update " + file, // the call a failed check names for a rewrite
    System.out::println,
    System.err::println);
Outcome outcome = ratchet.check(Path.of("target/pit-reports/mutations.xml"), Path.of("mutation-baseline.txt"));
System.exit(outcome.exitCode()); // 0, 1 or 2, as the script
```

`check` and `update` do what the script does. The library's tests run the script beside it on the same report and the
same file and compare the exit code, the lines printed and the bytes written, so a file written by one is read by the
other. These tests run on Linux. Three things are the library's own there: the reason it gives after a path it cannot
read or write, the reports it reads in an encoding the JDK's XML parser knows and the script's does not, and that it
refuses a report with a document type declaration, which a report of PIT does not have.

## The baseline file

One line per detected mutant: `class | method | mutator | description`. The line number is left out, so that code
moving up or down does not look like a new mutant; a mutant that occurs twice is two lines. Lines that start with `#` and
empty lines are ignored.

A mutant inside a lambda carries the name javac gives the lambda's method, `lambda$<method>$<n>`, where `<method>` is
the enclosing method (`new` in a constructor or an instance initializer, `static` in a static initializer). The name
stands in the `method` field, and also in the `description` of a mutator whose description names the method, such as
the return-value mutators. The number `<n>` comes from a counter: javac of JDK 23 and older counts the lambdas of the
whole class (a nested class counts its own), javac of JDK 24 and newer counts them per enclosing method name. A lambda
inserted or removed before others therefore renames the later ones, in the whole class or in the methods of that name,
and a move from javac 23 or older to javac 24 or newer renames lambdas as well. `check` then reports the detected
mutants of a renamed lambda as `gone from the report` under the old name and as `new and detected` under the new one,
although their code did not change. Where an old name now belongs to another lambda, the old line is held against that
lambda's mutants instead: it shows as `no longer detected` when that lambda's mutant with the same mutator and
description is not detected, which fails a `lenient` check too, and it shows nothing when that mutant is detected, even
if the renamed lambda's own mutant is no longer detected. See in the report which lambdas were renamed before you run
`update`, then commit the file; its diff shows the renamed lines.

`check` counts these pairs for you. When new and detected lines differ from lines of the file that are gone or no
longer detected only in a lambda's number (in the `method` field or in the `description`, in both forms javac writes,
also `lambda$<method>$<hash>$<n>` for a serializable lambda), it says how many after its counts:

```text
ratchet: 0 no longer detected, 2 gone from the report, 3 new and detected
ratchet: 2 new and detected differ from a line of the file only in a lambda's number; javac renumbers lambdas when one is inserted or removed before others, or when javac moves from 23 to 24; see which lambdas were renamed before you rewrite the file
```

The line changes neither the verdict nor the file: `strict` still fails on every difference, `lenient` still only on
`no longer detected`. It cannot name a loss that `check` does not print, such as the one above where an old name
matches a detected mutant of another lambda.

`update` writes the file grouped by class: a comment line naming the class, then the mutants of that class, each sorted
by `class`, `method`, `mutator` and `description`. Running `update` twice on the same report produces byte-identical
output, so `update` diffs stay quiet. `check` reads the file as a flat list: comment lines and empty lines are ignored,
and the order of the lines does not matter. Existing baseline files therefore keep working without any change: an
unsorted legacy file passes `check` against a matching report as long as the detected mutant multiset is unchanged.

```text
# The detected mutants of the last accepted PIT run, one per line:
# class | method | mutator | description
# mutation-ratchet (https://github.com/astrapi69/mutation-ratchet) fails when the detected mutants of a run
# are not these lines. Do not edit by hand. Rewrite with:
# mutation-ratchet.py update <mutations.xml> <this file>
# io.github.astrapi69.mutantenjagd.AgeCheck
io.github.astrapi69.mutantenjagd.AgeCheck | isAdult | BooleanTrueReturnValsMutator | replaced boolean return with true for io/github/astrapi69/mutantenjagd/AgeCheck::isAdult
io.github.astrapi69.mutantenjagd.AgeCheck | isAdult | ConditionalsBoundaryMutator | changed conditional boundary
```

The first file: run the action once with `mode: update`, take the file from the artifact `mutation-baseline` of that
run, and commit it. Or write it from a report where the build runs and commit it: `mvn mutation-ratchet:update`,
`./gradlew mutationRatchetUpdate`, or the script (`python3 mutation-ratchet.py update target/pit-reports/mutations.xml
mutation-baseline.txt`). The comment at the head of a written file names the call that rewrites it, so it differs with
the tool; comment lines are ignored, and a file written by one tool is read by the others.

## What `check` reports

The output of the action's own test after a test class of the companion project was deleted:

```text
report: 13 of 15 mutants detected (87%)
all-detected.baseline.txt: 15 detected mutants
no longer detected: io.github.astrapi69.mutantenjagd.PriceCalculator | total | MathMutator | Replaced integer multiplication with division
no longer detected: io.github.astrapi69.mutantenjagd.PriceCalculator | total | PrimitiveReturnsMutator | replaced int return with 0 for io/github/astrapi69/mutantenjagd/PriceCalculator::total
ratchet: 2 no longer detected, 0 gone from the report, 0 new and detected
ratchet: if this is the intended state, rewrite the file and commit it: mutation-ratchet.py update <mutations.xml> tests/fixtures/all-detected.baseline.txt
```

- **no longer detected**: the mutant is still in the report, and no test kills it any more.
- **gone from the report**: the mutant is not in the report any more, for example because its code was removed or a
  method renamed.
- **new and detected**: a detected mutant the file does not hold yet. This fails too, so that new code is protected as
  soon as its file is committed: the pull request rewrites the file, and the new lines stand in its diff.

The Maven plugin and the Gradle plugin write these lines to the log of the build, as errors when the check found a
difference, so that a quiet build shows them too. Their last line names their own call: `mvn mutation-ratchet:update`,
or `./gradlew mutationRatchetUpdate` (in a subproject with its path, as `./gradlew :app:mutationRatchetUpdate`).

When the difference is intended, take the file from the artifact of the failed run (or run `update`) and commit it.
The file does not make a loss impossible; it makes it visible where someone looks anyway.

### The job summary

In GitHub Actions the action also writes the result to the job summary, the page of the run, so that whoever reads a
red run does not have to search the log for it: the counts and a table of the changed mutants, the rows of the log in
the same order, at most 200 (the log holds the rest). With `strictness: lenient` the rows that do not fail the check
are marked `(information)`. For the run above:

```markdown
### Mutation ratchet: check, strict

13 of 15 mutants detected (87%). 2 no longer detected, 0 gone from the report, 0 new and detected.

| Change | Class | Method | Mutator | Description |
| --- | --- | --- | --- | --- |
| no longer detected | `io.github.astrapi69.mutantenjagd.PriceCalculator` | `total` | `MathMutator` | `Replaced integer multiplication with division` |
| no longer detected | `io.github.astrapi69.mutantenjagd.PriceCalculator` | `total` | `PrimitiveReturnsMutator` | `replaced int return with 0 for io/github/astrapi69/mutantenjagd/PriceCalculator::total` |

If this is the intended state, rewrite the file and commit it: `mutation-ratchet.py update <mutations.xml> tests/fixtures/all-detected.baseline.txt`.
```

Below it the action names the artifact that holds the file. A check without a difference writes one line, `update` one
line with the number of lines it wrote. Every cell is a code span, so that GitHub shows a class or a description as it
is, without turning a part of it into a mention, a link or math.

The script writes the section whenever the variable `GITHUB_STEP_SUMMARY` names a file, which GitHub Actions sets for
every step; elsewhere, in a local run or another CI, nothing changes. A summary that cannot be written is said on
standard error and changes neither the exit code nor the log. The Java library writes the same section through
`MutationRatchet.withJobSummary(Path)`, or `withJobSummaryFrom(System.getenv())` for the file of the variable.

The Maven and the Gradle plugin write it too when the build runs in GitHub Actions: they read the variable when the
goal or the task runs, so a stored Gradle configuration does not keep the file of an earlier step. Their section
names their own call for a rewrite, as their log does. In a multi-module build every module or subproject that runs the check adds
its own section. A summary they cannot write is a warning in the log of the build.

One limit stays: the file holds detected mutants only. New code without a test produces mutants that were never
detected, and the ratchet says nothing about them. That stays the job of a threshold; the ratchet complements it.

## Releasing

Work goes into `develop`; `main` takes releases only. A release takes three steps:

1. The maintainer says go for a version.
2. The version and its entry in [CHANGELOG.md](CHANGELOG.md) go into `develop`, `develop` goes into `main`, and the
   merge commit on `main` gets the tag `vX.Y.Z`.
3. The maintainer publishes the draft GitHub release with the Marketplace box ticked.

Afterwards `develop` moves to the next snapshot version.

The push of the tag starts the workflow Publish, which needs no approval and runs on its own: the Release gate on the
tag (a release version on its own tag, release versions of the Maven and Gradle versions the functional tests
download, the tests of the script on Linux and on Windows, the build with every test and the Javadoc without a cache,
the class files compiled for Java 11, no snapshot in any configuration and no pre-release on the runtime classpath), then
the validation of the Gradle plugin by the Gradle Plugin Portal, the library and the Maven plugin to Maven Central, the
Gradle plugin to the Gradle Plugin Portal, the workflow Reproducible build on the tag, and the draft GitHub release
with the CHANGELOG entry as its notes. Nothing is sent out unless the gate is green. A release that failed half-way is
resumed on its tag; every step that sends something out skips what its repository serves already. By the rules of the
project, tags are never moved or deleted; no setting of the repository prevents it. [RELEASING.md](RELEASING.md) has
the details. A change to the publishing is tried with a snapshot from `develop` before a tag depends on it; the
snapshot runs the snapshot job only, not the gate and not the release.

Reproducible build builds the tag twice, the second time in another language, time zone, umask and directory, and
compares the two builds; for a release tag it also compares the first build with what Maven Central and the Gradle
Plugin Portal serve for that version. The workflow can also be started by hand:

```sh
gh workflow run reproducible-build.yml --ref develop -f ref=vX.Y.Z
```

with `-f plugin_portal=false` while a new plugin still waits for the Gradle Plugin Portal's approval.

v1.1.0 is reproducible only in part (run 48812303723, 2026-12-11):

- The first build, in `en_US.UTF-8`, is bit-identical with what is published: with Maven
  Central in all 10 files of the core and the Maven plugin (POM, module, jar, sources jar, javadoc jar of each), and
  with the Gradle Plugin Portal in the 5 files of the Gradle plugin. The Portal serves a marker POM of its own, which
  is compared by the coordinates it declares and declares the same.
- The two builds agree in 10 of 16 files: the 3 POMs, the 3 jars, the 3 sources jars and the marker POM.
- They differ in 6: the javadoc jars of the core, the Maven plugin and the Gradle plugin, whose pages take the
  language of the build (`de_DE.UTF-8` in the second), and the 3 module files, which record the size and checksums of
  those javadoc jars.

Since #38 the build sets the javadoc's language. v1.2.1 and v1.3.0 are reproducible in full (the job
`reproducible-build` of the Publish runs 49550297256, 2026-12-15, and 49845730169, 2026-12-16): in each, the two
builds agree in 16 of 16 files, and the first build equals what Maven Central serves in all 10 files of the core and
the Maven plugin, and what the Gradle Plugin Portal serves in the 5 files of the Gradle plugin. The Portal's own
marker POM is compared by the coordinates it declares and declares the same. 1.2.0 was tagged but never published.

## License

[MIT](LICENSE)
