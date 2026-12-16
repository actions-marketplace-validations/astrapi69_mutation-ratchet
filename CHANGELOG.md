## Change log
----------------------

Version 1.3.0
-------------

The changes since 1.2.1: `check` says when new lines differ from lines of the file only in a lambda's number, the
Gradle plugin takes the strictness by its name without Gradle's deprecation warning, a lenient check names what it
lets pass, and the README corrects what it said about multi-module builds. Exit codes, defaults and the format of the
baseline file do not change. The snapshots of this cycle were published as 1.2.2-SNAPSHOT; the release is 1.3.0,
since the line in `check` and the methods `setStrictness(String)` of the Gradle plugin are new.

ADDED:

- when new and detected lines differ from lines of the file that are gone or no longer detected only in a lambda's
  number (`lambda$<method>$<n>`, also `lambda$<method>$<hash>$<n>` of a serializable lambda, in the method or the
  description), `check` says how many in one more line after its counts: "ratchet: N new and detected differ from a
  line of the file only in a lambda's number; javac renumbers lambdas when one is inserted or removed before others,
  or when javac moves from 23 to 24; see which lambdas were renamed before you rewrite the file"; the script and the
  core print the same line, the verdict and the file format do not change (#77, #79)
- the README explains why the mutants of a lambda can show up in `check` although their code did not change: javac
  names a lambda's method `lambda$<method>$<n>` and counts `<n>` per class (JDK 23 and older) or per enclosing method
  name (JDK 24 and newer), so a lambda inserted or removed before others, or a move from javac 23 to 24, renames the
  later ones; `check` then shows them as gone and new, or as no longer detected where an old name passed to another
  lambda (#76, #79)

CHANGED:

- the classes of the Gradle plugin, `MutationRatchetExtension`, `MutationRatchetCheck`, `MutationRatchetUpdate` and
  the abstract `MutationRatchetTask`, take Gradle's `ObjectFactory` in their constructor, which Gradle injects; their
  constructors without arguments are gone, and their `getStrictness()` is no longer abstract. A build that applies the
  plugin and sets its properties changes nothing.
  A class of your own that extends one of the tasks declares a constructor annotated with `@Inject` that takes an
  `ObjectFactory` and passes it on (#74, #78)
- a release needs no approval any more: the push of the tag starts the workflow Publish, which runs the Release gate
  on the tag first and sends nothing out unless it is green; the job that publishes no longer waits in the environment
  `publishing` (#69)
- RELEASING.md and the README describe the release in three steps: the go, version and tag, the draft release
  published with the Marketplace box ticked (#69)

FIXED:

- a lenient check that passes with mutants gone from the report or new and detected no longer ends with "the detected
  mutants of the report are the lines of" the file; the script and the core end every lenient check with a difference
  with the same summary, `ratchet: lenient: N no longer detected, N gone from the report, N new and detected; only no
  longer detected fails the check`, and the hint how to rewrite the file; exit codes unchanged. A failing lenient
  check printed `ratchet: N regression(s) (no longer detected), ...` from the script and `ratchet: N regressions (no
  longer detected), ...` from the core and both plugins; it prints the same summary now, so a step that searches the
  output for "regression" finds nothing any more (#72)
- the Gradle plugin takes `strictness = 'lenient'`, as the README writes it, without Gradle's deprecation warning
  "Assigning String value 'lenient' to property of enum type", which Gradle 10 turns into an error; the name may be
  in any case, `null` brings back the default, and an unknown name fails the build with "strictness must be strict or
  lenient, not '...'"; the enum constant and a provider still work (#74)
- the same for a strictness set on a task, `tasks.named('mutationRatchetCheck') { strictness = 'lenient' }`: no
  deprecation warning, the same message for an unknown name, `null` brings back the extension's strictness; the
  task's value still wins over the extension's (#78)
- the README no longer says that the other modules or subprojects still run their checks when one fails: Maven stops
  at the first failing module and Gradle at the first failing task; it now names `mvn --fail-at-end`, which still
  skips the modules that depend on a failing one, and `./gradlew --continue`, and functional tests pin both ways (#73)
- the README's examples name 1.2.1, the first published version with `strictness`; they named 1.1.0, which lacks the
  input the README documents. The README names what Reproducible build measured for v1.2.1: reproducible in full,
  and equal to what Maven Central and the Gradle Plugin Portal serve (#70, #71)

Version 1.2.1
-------------

The changes of 1.2.0, published. 1.2.0 was tagged but never reached Maven Central or the Gradle Plugin Portal: its
publish workflow skipped every run started by hand with a release target, and a tag is never moved. A build that names
1.2.0 as a dependency finds nothing; use 1.2.1. 1.2.1 carries everything listed under Version 1.2.0 in CHANGELOG.md
and changes no code of the library, the script or the plugins: only the publishing changes.

FIXED:

- a release is published from its tag: in 1.2.0 the jobs of the publish workflow named each other in `needs:`, and a
  job whose needed job was skipped was skipped too, so every run started by hand with a release target skipped every
  job (#64)
- Reproducible build compares a release with what Maven Central and the Gradle Plugin Portal serve: started by the
  push of a tag, it built `HEAD` as version 0.0.0 and compared nothing with them, and it ran before anything was
  published (#64)

CHANGED:

- a release runs in one job after one approval: the push of the tag starts it; the Central Portal publishes the
  deployment of the core and the Maven plugin once it is validated (`publishingType` AUTOMATIC); the Gradle plugin
  follows once Maven Central serves the files of both; after that job, Reproducible build runs on the tag and a draft
  GitHub release takes this entry as its notes. A release that failed half-way resumes on its tag and skips what is
  out already; a repository counts as serving a version only when it answers HTTP 200, since the Gradle Plugin Portal
  answers a file it lacks with a redirect. The publish workflow no longer runs on pull requests, where its validation
  could never pass (#64)
- RELEASING.md and the README describe that process (#64)

Version 1.2.0
-------------

Tagged on 2026-12-12 and never published to Maven Central or the Gradle Plugin Portal; its changes are released in
1.2.1.

The next cycle: configurable strictness for `check`, baseline files grouped by class for readability, multi-module
builds with custom PIT report paths, and cross-platform test runs. The library and both plugins keep their defaults
unchanged, so existing callers and baseline files keep working without any change.

ADDED:

- configurable strictness for `check`: `strict` (the default, unchanged since 1.0.0) fails on every difference: no
  longer detected, gone from the report, and new and detected; `lenient` fails only on a mutant that is no longer
  detected, and reports deletions and newly detected mutants as information. Available in the core
  (`MutationRatchet(rewriteCall, out, err, Strictness)`), the script (`lenient` as a fourth argument, after the
  baseline file), the Maven plugin
  (`mutationRatchet.strictness`), the Gradle plugin (`strictness = 'lenient'`) and the GitHub Action (`strictness`).
  (#41, #42, #45)
- `update` writes the baseline file grouped by class: a comment line naming the class, then the mutants of that class,
  each sorted by class, method, mutator and description. Running `update` twice produces byte-identical output.
  `check` keeps reading the file as a flat list: comment lines and empty lines are ignored, line order does not matter,
  so existing baseline files keep working without any change. Applied identically in the core and the script. (#44)
- functional tests for multi-module Maven and Gradle builds: each module or subproject has its own `report` and
  `baseline`, resolved relative to its own POM or build script. That a failing module does not stop the others holds
  only when Maven or Gradle is told to go on, for example with `mvn --fail-at-end` or `./gradlew --continue`, and
  Maven still skips the modules that depend on a failing one; see 1.3.0 (#46, #73)
- README: a multi-module Maven section and a multi-module Gradle section show how each module names its own report
  and baseline file, and how a failing module is reported; its claim that the others still run was corrected in
  1.3.0 (#46, #73)
- shared edge-case fixture matrix across script, core and plugins: empty reports, malformed XML, non-UTF-8 baseline
  files, pipe characters or special symbols in descriptions, and duplicate mutants; all implementations assert the
  same exit codes (0, 1, 2) and consistent diagnostic messages. The intentional difference that the Java XML parser
  accepts some encodings Python's parser does not is tested and documented in the edge-case tests. (#47)
- README: a concise Quickstart section (generate initial baseline, enforce check in CI, update baseline intentionally)
  near the top, typical pull request scenarios (weakened test, deleted code, newly covered code), and the ratchet as a
  deterministic guardrail for AI-assisted coding workflows. (#43)
- Publish workflow guards (#49): `validate-gradle-plugin` runs before `release-maven-central` and
  `release-gradle-plugin-portal` via `needs:`, so a release cannot bypass plugin validation. A
  `pull_request` trigger on `publish.yml` changes runs validation and a snapshot publish on
  `develop` before a tag depends on a changed workflow. Release tags `v*` must be protected by a
  repository ruleset (configure in Settings > Rules) so they cannot be moved or deleted. The `needs:` order of these
  jobs is what kept 1.2.0 from being published, and the `pull_request` trigger could never pass; 1.2.1 replaces both
  with one job and removes the trigger. The advice to protect `v*` tags with a ruleset stands.
- CI runs `mutation-ratchet-core` tests on ubuntu-latest, windows-latest and macos-latest (#48). Path separators in
  conformance tests are normalised so that Python (backslashes on Windows) and the core (forward slashes) compare
  equal on every operating system.
- Reproducible build verification runs automatically on every release tag `v*` (#50): the workflow `reproducible-build.yml`
  builds the tag twice in another language, time zone, umask and directory, and compares the two builds bit-for-bit;
  for a release tag it also compares with what Maven Central and the Gradle Plugin Portal serve. Started by the push
  of the tag, it did not compare with them (see 1.2.1).

FIXED:

- spotless formatting of the new code in `MutationRatchet.java` (the `byClass` map) and
  `MutationRatchetTask.java` (the `strictness` constructor call) so the CI `spotlessJavaCheck` passes.

Version 1.1.0
-------------

The ratchet on the Java side: a library, a Maven plugin and a Gradle plugin that do what the script does, for builds
that run PIT without a GitHub workflow step in between. The library and the Maven plugin are published to Maven
Central as `io.github.astrapi69:mutation-ratchet-core` and `io.github.astrapi69:mutation-ratchet-maven-plugin`, the
Gradle plugin to the Gradle Plugin Portal as `io.github.astrapi69.mutation-ratchet`. Their classes are compiled with
`--release 11`, the Java release PIT 1.30.2 itself is built for, so that the JVM of a build that runs PIT can load
them; their tests run on JDK 25 only. Measured before the release by the release gate (run 48736254183, commit
c9860f0, Temurin JDK 25.0.5 on `ubuntu-latest`): the 74 tests of the library, the 30 of the Gradle plugin, whose
functional tests run on Gradle 8.14.4 and 9.9.4, and the 34 of the Maven plugin, whose functional tests run on Maven
3.9.16 and 3.10.3, passed; they cover 98.8 % of the instructions and 97.3 % of the branches of the library, and every
instruction and branch of both plugins. The 26 tests of the script passed on `ubuntu-latest` with Python 3.14.4 and on
`windows-latest` with Python 3.12.10.

ADDED:

- the ratchet in Java, `io.github.astrapi69:mutation-ratchet-core`, without a dependency but the JDK: the methods
  `check` and `update` of `MutationRatchet` do what the script does and write the same lines; the tests run the
  script beside it on the same report and file and compare the exit code, the lines printed and the bytes written.
  Three things are the library's own: the reason it gives after a path it cannot read or write, a report with a
  DOCTYPE, which it refuses (the script reads it), and a report in an encoding the JDK knows and Python's parser does
  not, which it reads (#12)
- the Gradle plugin `io.github.astrapi69.mutation-ratchet`: the tasks `mutationRatchetCheck` and
  `mutationRatchetUpdate`, the extension `mutationRatchet { report; baseline }`, unless set
  `build/reports/pitest/mutations.xml` and `mutation-baseline.txt`; both tasks run after a task named `pitest` of the
  same project when it is in the same call; tested on Gradle 8.14.4 and 9.9.4 (#13, #28)
- the Maven plugin `io.github.astrapi69:mutation-ratchet-maven-plugin`: the goals `mutation-ratchet:check`, whose
  default phase is `verify`, and `mutation-ratchet:update`; the parameters `report` (property
  `mutationRatchet.report`, unless set `target/pit-reports/mutations.xml`) and `baseline` (property
  `mutationRatchet.baseline`, unless set `mutation-baseline.txt` beside the POM); tested on Maven 3.9.16 and 3.10.3
  (#14, #23)
- the README: how to use the Maven plugin, the Gradle plugin and the library; its section on releasing names the
  release gate and the workflow that publishes (#21)

FIXED:

- `check` right after `update`, on the same report, found a difference when the report held a detected mutant whose
  class or description is empty: its line was written with the space of the separator at its end or start and read
  without it. The line is now written as it is read; every other line is written as before (#15)
- `update` of the script wrote the baseline file on Windows with a carriage return and a line feed after every line,
  while the Java library writes a line feed alone, so the same file differed in every line depending on who last
  wrote it. The script now writes a line feed on every platform too; `check` reads both, and a file written on
  Windows by an earlier version gets line feeds at its next `update` (#25, #27)

Version 1.0.0
-------------

The first release: the ratchet of chapter 8 of the book Mutation Testing in Practice, taken over from its companion
project mutantenjagd, as a GitHub Action. Measured on develop before the release (CI run 48556159755, commit 9c3ffea,
`ubuntu-latest` with Python 3.14.4): 23 tests of the script, and four calls of the action with the files it uploads.

ADDED:

- the ratchet script `mutation-ratchet.py`: `check` compares the detected mutants of PIT's `mutations.xml` with a
  baseline file of one line per detected mutant (`class | method | mutator | description`, no line number) and exits
  with 0 (equal), 1 (a difference: no longer detected, gone from the report, or new and detected) or 2 (cannot do its
  work); `update` rewrites the file. Python standard library only, tested against the PIT reports of the companion
  project's measurement run for chapter 8 (#3)
- the GitHub Action, a composite action: inputs `report`, `baseline`, `mode` (`check` or `update`) and
  `artifact-name`, output `exit-code`. When `check` finds a difference it uploads the baseline file as the run would
  write it, and with `update` the file it wrote, so that the file can be taken from the run and committed (#4)
- the README: where the ratchet comes from, how to use the action with Maven and Gradle, its inputs and exit codes,
  the baseline file and what `check` reports (#4)

CHANGED:

- against the script in mutantenjagd, the messages print the call `mutation-ratchet.py update <mutations.xml> <file>`
  instead of the companion project's script path, and the header of the written file names this repository (#4)

FIXED:

- against the script in mutantenjagd, a baseline file that is not UTF-8 ends `check` with exit code 2 and a message
  that names the file, not with a traceback and exit code 1, which the action took for a difference (#5)
- a report whose XML declaration names an encoding the XML parser cannot map (an unknown or a multi-byte one) ends
  with exit code 2 and a message that names the report, not with a traceback and exit code 1 (#6)
