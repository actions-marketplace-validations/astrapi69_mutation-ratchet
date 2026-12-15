# Publishing a release

A release publishes:

- `io.github.astrapi69:mutation-ratchet-core` to Maven Central (Central Portal)
- `io.github.astrapi69:mutation-ratchet-maven-plugin` to Maven Central (Central Portal)
- `io.github.astrapi69.mutation-ratchet` to the Gradle Plugin Portal
- the GitHub Action, by the tag itself and a GitHub release in the Marketplace

## In short

1. The maintainer says go for version `X.Y.Z`.
2. The version is set, merged into `main` and tagged `vX.Y.Z`. The tag starts the workflow **Publish**, which does
   everything else on its own. No approval, no other workflow to start.
3. The maintainer publishes the draft release `vX.Y.Z` with *Publish this Action to the GitHub Marketplace* ticked.

Afterwards `develop` moves to the next snapshot version.

---

## Step 2 in detail: version, merge, tag

1. A pull request into `develop` sets `projectVersion=X.Y.Z` in `gradle.properties` (not `-SNAPSHOT`) and writes the
   entry `Version X.Y.Z` in `CHANGELOG.md`. The Maven and Gradle versions the functional tests download
   (`functionalTestGradleVersions`, `functionalTestMavenVersions`) are release versions (no milestone, RC, alpha, beta,
   preview); the gate checks them only after the tag, so a pre-release there would cost a version number.
2. A pull request from `develop` into `main` is merged. Its merge commit is the release commit.
3. The tag, on that commit:

   ```sh
   git fetch origin
   git tag -a vX.Y.Z -m "mutation-ratchet X.Y.Z" origin/main
   git push origin vX.Y.Z
   ```

Tags are never moved or deleted.

## What Publish does after the tag

| Order | What happens |
|---|---|
| 1 | **Release gate** on the tag: a release version on its own tag, release versions of the Maven and Gradle versions the functional tests download, the tests of the script on Linux and Windows, the full build without cache with every test and the Javadoc, the coverage as a report (no threshold), class files for Java 11, no snapshot in any configuration (the build scripts included), no pre-release on the runtime classpath. Nothing goes out unless all of it is green. |
| 2 | Build and test from the tag. |
| 3 | The Gradle Plugin Portal validates the Gradle plugin; nothing is uploaded. |
| 4 | The core and the Maven plugin go to the Central Portal as one deployment, which publishes itself once validated (`publishingType = 'AUTOMATIC'` in `build.gradle`). |
| 5 | The job waits until Maven Central serves the POMs, jars and signatures of both. |
| 6 | The Gradle plugin goes to the Gradle Plugin Portal, and the job waits until the Portal serves it. |
| 7 | Side by side: **Reproducible build** builds the tag twice and compares both builds, and what Maven Central and the Plugin Portal serve; and a draft GitHub release `vX.Y.Z` is created, with the entry `Version X.Y.Z` of `CHANGELOG.md` as its notes. The draft does not wait for Reproducible build; look at its result before publishing the draft. |

Required repository secrets: `CENTRAL_PORTAL_TOKEN_USERNAME` / `CENTRAL_PORTAL_TOKEN_PASSWORD` (Central Portal),
`GPG_PRIVATE_KEY` / `GPG_PASSPHRASE` (signing; optional `GPG_KEY_ID` when the key holds a subkey alone),
`GRADLE_PUBLISH_KEY` / `GRADLE_PUBLISH_SECRET` (Gradle Plugin Portal).

## Step 3 in detail: the GitHub release

GitHub, Releases, the draft `vX.Y.Z`, *Edit*: tick *Publish this Action to the GitHub Marketplace*, make sure *Set as
the latest release* is ticked, *Publish release*. The GitHub documentation describes the Marketplace only through that form,
so this step stays by hand.

## After the release

On `develop`, set the next snapshot version (`projectVersion=X.Y.(Z+1)-SNAPSHOT`).

---

## When something fails

**The Release gate is red.** Nothing was sent out. When the cause lies outside the commit (a runner was lost, a
repository answered 5xx), *Re-run failed jobs* in the run; GitHub re-runs the jobs that need them too, so the release
follows a green gate. When the commit itself is the cause, the tag stays; fix it in a pull request and release the
next patch version. To spare a tag, the gate can also be started on `main` before the tag:
`gh workflow run release-gate.yml --ref main`.

**A later step failed.** Re-run the failed jobs of the run, or start **Publish** on the tag with the target `release`:

```sh
gh workflow run publish.yml --ref vX.Y.Z -f target=release
```

Every step that sends something out first asks whether its repository serves the version already (an answer of
exactly 200; the Plugin Portal answers a file it lacks with a redirect), and skips what is out. A version at Maven
Central or the Gradle Plugin Portal is fixed once published; neither takes it a second time.

One case needs a look first: when the job failed after the upload to the Central Portal (the upload step ran out of
time, or the job waited 60 minutes for Maven Central in vain), the deployment may still be on its way. Open it in the
Central Portal (Deployments). While it is `PUBLISHING`, wait until Maven Central serves the version, then re-run: the
upload is skipped and the job goes on with the Gradle plugin. Only a deployment that `FAILED` is uploaded again by a
re-run.

**A run refuses to publish.** A release is uploaded only from its tag `refs/tags/vX.Y.Z`. The workflow checks that in
the step "The version and the ref fit together", and `gradle/uploads.gradle` checks for every task that sends
something out that the ref is a tag `v...`:

```
A release uploads only from its tag. This run builds refs/heads/release/X.Y.Z,
so X.Y.Z is not uploaded.
```

Start the release on the tag, never on a branch. A workflow started by hand runs the workflow file of the ref it is
started on, so a tag always publishes with the workflow it was tagged with.

## Trying a change to the publishing

After a change to `publish.yml` or `gradle/uploads.gradle`, publish a snapshot from `develop` (a `-SNAPSHOT` version)
before a tag depends on the change:

```sh
gh workflow run publish.yml --ref develop -f target=snapshot
```

It signs and uploads the core and the Maven plugin to the snapshot repository of Maven Central. It runs the job
`snapshot` only: the jobs `gate` and `release` run on the push of a tag or with the target `release`. That the gate
holds the release can be seen without publishing: started with the target `release` on `develop`, the gate fails on the `-SNAPSHOT` version and the job
`release` is skipped.
