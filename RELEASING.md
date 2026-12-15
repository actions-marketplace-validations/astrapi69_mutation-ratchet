# Publishing a release

This document describes how a new version of mutation-ratchet is published:

- `io.github.astrapi69:mutation-ratchet-core` to Maven Central (Central Portal)
- `io.github.astrapi69:mutation-ratchet-maven-plugin` to Maven Central (Central Portal)
- `io.github.astrapi69.mutation-ratchet` to the Gradle Plugin Portal
- the GitHub Action, by the tag itself and a GitHub release in the Marketplace

From a finished state on `develop` to a published release the maintainer does five things: merge the release pull
requests, start the Release gate, push the tag, approve the publishing once, and publish the draft release. Everything
else runs in the workflow **Publish**.

---

## Step 1: The release commit

1. All work is merged into `develop`.
2. A pull request into `develop` sets `projectVersion=X.Y.Z` in `gradle.properties` (not `-SNAPSHOT`) and writes the
   entry `Version X.Y.Z` in `CHANGELOG.md`. The Maven and Gradle versions the functional tests download
   (`functionalTestGradleVersions`, `functionalTestMavenVersions`) are release versions (no milestone, RC, alpha, beta,
   preview).
3. A pull request from `develop` into `main` is merged. The merge commit on `main` is the release commit.

## Step 2: The Release gate

GitHub, Actions, **Release gate**, *Run workflow* on `main`, or:

```sh
gh workflow run release-gate.yml --ref main
```

All three jobs must be green on the release commit:

- `version`: the version is a release version, the tag `vX.Y.Z` is free
- `script`: the tests of the Python script on Linux and Windows
- `gradle`: the full build without cache, all tests, Javadoc, coverage, Java 11 class files, no snapshot and no
  pre-release on the runtime classpath

If a job is red, do not tag. Fix it in a pull request, merge it into `main` the same way, and run the gate again.

## Step 3: The tag

```sh
git fetch origin
git tag -a vX.Y.Z -m "mutation-ratchet X.Y.Z" <the release commit on main>
git push origin vX.Y.Z
```

Tags are never moved or deleted. A tag that cannot be published stays, and the release goes out under the next patch
version (1.2.0 is such a tag: its workflow could not publish it, and its changes go out as 1.2.1).

## Step 4: One approval

The push of the tag starts **Publish**. Its job `release` waits in the environment `publishing` for the maintainer's
approval: GitHub, Actions, the run of the tag, *Review deployments*, `publishing`, *Approve and deploy*. That is the
only approval of the release. Then, on its own:

| Order | What happens |
|---|---|
| 1 | Build and test from the tag. |
| 2 | The Gradle Plugin Portal validates the Gradle plugin; nothing is uploaded. Nothing is published while the Portal would refuse the plugin. |
| 3 | The core and the Maven plugin go to the Central Portal as one deployment. It is validated and then published by the Central Portal (`publishingType = 'AUTOMATIC'` in `build.gradle`); the task waits until it is `PUBLISHED`. |
| 4 | The job waits until Maven Central serves the POMs, jars and signatures of both. |
| 5 | The Gradle plugin goes to the Gradle Plugin Portal, and the job waits until the Portal serves it. |
| 6 | **Reproducible build** builds the tag twice and compares both builds, and what Maven Central and the Plugin Portal serve. |
| 7 | A draft GitHub release for the tag is created, with the entry `Version X.Y.Z` of `CHANGELOG.md` as its notes. |

Required repository secrets: `CENTRAL_PORTAL_TOKEN_USERNAME` / `CENTRAL_PORTAL_TOKEN_PASSWORD` (Central Portal),
`GPG_PRIVATE_KEY` / `GPG_PASSPHRASE` (signing; optional `GPG_KEY_ID` when the key holds a subkey alone),
`GRADLE_PUBLISH_KEY` / `GRADLE_PUBLISH_SECRET` (Gradle Plugin Portal).

## Step 5: The GitHub release

Open the draft release `vX.Y.Z`, tick *Publish this Action to the GitHub Marketplace*, check the notes, and publish it.
The GitHub documentation describes the Marketplace only through that form, so the workflow leaves this step to the
maintainer.

## After the release

On `develop`, set the next snapshot version (`projectVersion=X.Y.(Z+1)-SNAPSHOT`), so that snapshot publishes work on
`develop` again. `main` stays at the release version until the next release.

---

## When a release fails half-way

Re-run the failed job of the run, or start **Publish** on the tag with the target `release`:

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

## Why a run refuses to publish

A release is uploaded only from its tag `refs/tags/vX.Y.Z`. The workflow checks that in the step "The version and the
ref fit together", and `gradle/uploads.gradle` checks it again for every task that sends something out:

```
A release uploads only from its tag. This build builds refs/heads/release/X.Y.Z,
so X.Y.Z is not uploaded.
```

Start the release on the tag, never on a branch. A workflow started by hand runs the workflow file of the ref it is
started on, so a tag always publishes with the workflow it was tagged with.

## Rehearsing a change to the publishing

After a change to `publish.yml` or `gradle/uploads.gradle`, run a snapshot on `develop` (a `-SNAPSHOT` version) before
a tag depends on the change:

```sh
gh workflow run publish.yml --ref develop -f target=snapshot
```

It signs and uploads the core and the Maven plugin to the snapshot repository of Maven Central, after the same
approval.
