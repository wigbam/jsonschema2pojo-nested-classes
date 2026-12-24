# Release procedure

The root POM is the single version authority. Main and PRs targeting main must always use a SNAPSHOT version with SCM tag HEAD. Configure CI as a required check in branch protection. Stable release commits are isolated from main and must never be merged into it.

We use the standard [Maven Release Plugin](https://maven.apache.org/maven-release/maven-release-plugin/), [Versions Maven Plugin](https://www.mojohaus.org/versions/versions-maven-plugin/) and [Sonatype Central Publishing Maven Plugin](https://central.sonatype.org/publish/publish-portal-maven/). Source, Javadoc, GPG and deploy plugins are pinned in the POM. Use Maven 3.9+ and JDK 17+ for development/release; production classes still target Java 8.

## Before staging

- Ensure the current main SNAPSHOT matches the intended release version, with release notes under the Unreleased changelog heading.
- Confirm the five required workflows (CI, Consumer integration, Upstream compatibility, CodeQL, Release dry run) pass on the exact main commit. Review open security alerts.
- Keep the protected GitHub environment maven-central restricted to main, with the existing reviewer approval and environment secrets GPG_PRIVATE_KEY, GPG_PASSPHRASE, CENTRAL_USERNAME and CENTRAL_PASSWORD. Central credentials are user token credentials, not account passwords. Publish and verify the corresponding public signing key.
- Repository policies must permit the workflow's scoped contents:write and actions:write permissions for refs and explicit workflow dispatch. Never disclose or commit secrets.

## 1. Prepare and stage

Run **Release to Maven Central** (release.yml) from main:

| Input | First release |
| --- | --- |
| operation | stage |
| version | 1.0.0 |
| next_version | 1.1.0-SNAPSHOT |
| stage_run_id | empty |
| upload | true to upload for manual validation/publication; false to generate a signed bundle only |

Approve the protected environment deployment. The workflow checks the current main commit, rejects existing release coordinates/tags, and prepares the release in an isolated local branch. The only project-specific preparation is dating the changelog on that local branch.

Maven then runs the standard preparation goal:

```sh
mvn -B release:prepare -DpushChanges=false -Dresume=false \
  -DreleaseVersion=1.0.0 -DdevelopmentVersion=1.1.0-SNAPSHOT -Dtag=v1.0.0
```

Maven transforms the POM and SCM metadata, runs clean verify, creates the release commit and annotated tag, then prepares the next development version locally. Neither intermediate commit is pushed to main. The release tag and its candidate branch release-candidates/v1.0.0 are pushed atomically after local preparation succeeds. The workflow explicitly dispatches all five verification workflows on the exact stable candidate (a GITHUB_TOKEN push alone does not trigger ordinary push workflows). Any failed check prevents staging; a tag may therefore exist for an unpublished candidate.

Once checks pass, the release uses the actual tagged checkout and the standard Maven deploy lifecycle:

```sh
mvn -B -Prelease -Dcentral.skipUpload=false clean deploy
```

The Source, Javadoc and GPG plugins produce and sign the artifacts; the Central Publishing plugin assembles the ZIP, generates checksums and, when explicitly enabled, uploads it. autoPublish is false and waitUntil is validated. The default central.skipUpload=true prevents inadvertent upload. No production key or credentials are used by normal CI.

We deploy directly from the verified tagged checkout rather than invoking release:perform, which would check it out again in another directory. An independent post-build check verifies the bundle contents, POM, signatures, checksums and Java 8 bytecode. The GitHub Actions run stores the bundle and reports the tag and staging run ID.

## 2. Publish manually

Inspect the deployment at https://central.sonatype.com/publishing/deployments. If upload was false, download the run artifact central-bundle-VERSION, extract central-bundle.zip and upload that inner ZIP manually.

Wait for validation and verify coordinates io.github.wigbam:jsonschema2pojo-nested-classes:VERSION. Click Publish only when satisfied with validation and the independent release checks. Maven Central releases are immutable.

## 3. Finalize

After all four artifacts are visible in the public Maven Central repository, run the same workflow from main:

| Input | First release |
| --- | --- |
| operation | finalize |
| version | 1.0.0 |
| next_version | 1.1.0-SNAPSHOT |
| stage_run_id | successful staging run ID |
| upload | false (ignored for finalize) |

Finalization compares the public POM, binary, sources and Javadoc files with the staged bundle and verifies the tag. It creates the GitHub release from the tagged changelog notes. Then the Versions Maven Plugin updates main directly to the next SNAPSHOT, keeps the released changelog and starts a fresh Unreleased section. Main must still be at the original development commit; concurrent changes cause a safe stop rather than an overwrite. After successful publication verification, GitHub release creation and advancement of main, the workflow deletes the temporary release-candidates/vVERSION branch (only if it still points to the verified release commit and the annotated tag still identifies that commit). The immutable release tag is retained. A missing candidate branch is harmless; a moved ref or failed deletion is reported without invalidating the release. Failed finalization before this point retains the branch for recovery. The workflow then dispatches independent development CI and exits without waiting for its results. The release is complete once the publication has been verified, the GitHub release exists and main has advanced. Dispatch failures are reported as warnings and missing workflows can be run manually; neither dispatch failures nor subsequent development CI results invalidate the release.

Verify a clean consumer install from Central:

```sh
RELEASE_REPO="$(mktemp -d)"
mvn -U -Dmaven.repo.local="$RELEASE_REPO" \
  -f consumer-tests/maven/pom.xml -Dextension.version=1.0.0 \
  -Dupstream.version=1.3.3 clean verify
```

## Retry and recovery

- If the tag/candidate already exists and publication has not occurred, inspect the portal and choose resume with the same version. The immutable Maven-created tag is reused, checks are rerun, and no new tag is created.
- Do not retry uploads blindly; the portal may have received a deployment even if the request failed. Use bundle-only mode if appropriate. Never force-move a release tag. If source changes are necessary, review recovery explicitly.
- Keep the staging artifact until finalization (retention: 30 days). If it expires or the original upload fails validation, retain the signed bundle and review recovery manually; do not bypass the public artifact comparison.
- If main advanced independently, reconcile the next SNAPSHOT and changelog in a reviewed commit. If branch rules prevent a GitHub Actions push, follow the normal reviewed change procedure.

## Dry run

The Release dry run workflow actually executes release:prepare with pushChanges=false on a local branch, validates the resulting tag and next version, builds from the stable commit and runs deploy with central.skipUpload=true and a disposable signing key. It independently verifies the Sonatype-produced ZIP and compares the three unsigned JARs from separate build directories. Nothing is pushed, uploaded to Central or published, and the disposable key is destroyed. Its artifact is NOT FOR PUBLICATION.

A successful dry run is evidence of Maven release preparation and bundle generation, not evidence that production credentials or Central publication have succeeded.
