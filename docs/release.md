# Release procedure

**Development invariant:** main and pull requests targeting main always use a SNAPSHOT version. Stable versions exist only on isolated release commits, never merged into main. The root POM is the version authority; scripts/release-version.py synchronizes the POM, SCM tag, README, changelog and consumer defaults. CI rejects inconsistent metadata and non-SNAPSHOT main/PR builds. Configure the CI checks as required branch protection checks if enforcing this at merge time.

The Release to Maven Central workflow uses a signed repository-layout ZIP and the official Central Portal user-managed upload API. It does not publish automatically. There is deliberately no OSSRH staging configuration or direct automatic Maven deploy. See https://central.sonatype.org/publish/requirements/ and https://central.sonatype.org/publish/publish-portal-api/.

## Before staging

- Confirm the five required workflows (CI, Consumer integration, Upstream compatibility, CodeQL, Release dry run) pass on the current main commit. Review security alerts.
- Keep the desired release version on main as MAJOR.MINOR.PATCH-SNAPSHOT. Add the release notes under the Unreleased changelog heading. Do not remove the SNAPSHOT suffix, edit the SCM tag, or create a release tag by hand.
- Repository Settings > Environments > maven-central: restrict deployments to main and configure required reviewers if available. The environment secrets are GPG_PRIVATE_KEY (ASCII-armored private key), GPG_PASSPHRASE, CENTRAL_USERNAME and CENTRAL_PASSWORD (Central Portal token credentials). Never expose them in source or logs. Publish and verify the corresponding public key on a supported key server. Keep an offline backup.
- The workflow uses the GitHub Actions token with scoped contents:write and actions:write permissions for candidate/tag creation, explicit workflow dispatch and finalization. Repository/organization policies must allow these operations. The signing job does not persist Git credentials.

## 1. Stage the release

On the main branch manually run **Release to Maven Central** (release.yml):

| Input | First release example |
| --- | --- |
| operation | stage |
| version | 1.0.0 |
| next_version | leave empty |
| stage_run_id | leave empty |
| upload | true to stage in Central; false for signed bundle only |

The workflow:

1. Validates the requested version, checks that the current main SNAPSHOT matches it, requires the latest successful workflows on that exact development commit and rejects already-published coordinates.
2. Creates a separate one-parent commit containing only the deterministic version metadata changes, including the UTC release-preparation date, and pushes it to release-candidates/v1.0.0. It never writes a stable version to main. Candidate branches must not be merged into main.
3. Explicitly dispatches all five verification workflows on the candidate branch and requires all to pass for that exact SHA. A push using GITHUB_TOKEN does not by itself trigger ordinary push workflows.
4. Requests the protected maven-central environment approval, revalidates the candidate and checks, builds with the production signing key, verifies Java 8 bytecode, signatures and checksums, and records the staged bundle plus its provenance manifest in the run artifact.
5. Creates the annotated v1.0.0 tag on the verified candidate commit, never force-updating an existing tag. If upload is true, stages the bundle through the Central Portal USER_MANAGED API. The workflow summary records the tag SHA, staging run ID and, if uploaded, deployment ID.

The stage job may be approved only after reviewing the candidate and verification results. No manual tag creation is needed. The candidate branch and immutable tag are retained as release evidence.

## 2. Validate and publish manually

Open https://central.sonatype.com/publishing/deployments and review the deployment. If upload was false, download the run artifact central-bundle-VERSION, extract its inner central-bundle.zip and upload that ZIP manually. The outer GitHub artifact also includes a provenance manifest and is not the Central bundle.

Wait for validation, inspect the coordinates, then click Publish only if satisfied. Maven Central releases are immutable. Never upload a disposable dry-run bundle.

## 3. Finalize after publication

After the deployment is published and the artifacts are available from the public Maven Central repository, run the **same workflow** again from main:

| Input | First release example |
| --- | --- |
| operation | finalize |
| version | 1.0.0 |
| next_version | 1.1.0-SNAPSHOT |
| stage_run_id | staging run ID from the previous workflow summary |
| upload | false (ignored for finalize) |

Finalization verifies the existing annotated tag, candidate provenance, verification runs and staging manifest, then retrieves the four public Maven Central artifacts (POM, binary, sources, Javadoc) and compares their bytes to the staged bundle. It creates the GitHub release from the tagged changelog notes only after that comparison succeeds. It then advances main to the requested next SNAPSHOT, keeps the released changelog entry and starts a fresh Unreleased section. The main update is guarded by an exact ref lease, and the five workflows are explicitly dispatched on the new development commit.

If main changed since the candidate was created, the workflow will not overwrite those changes. The GitHub release may already have been created after successful publication; reconcile the new SNAPSHOT version and changelog in a reviewed commit instead. A retry recognizes an already-advanced main if the requested SNAPSHOT and released changelog match.

Verify a clean Maven consumer resolution from Central (no locally installed release):

```sh
RELEASE_REPO="$(mktemp -d)"
mvn -U -Dmaven.repo.local="$RELEASE_REPO" \
  -f consumer-tests/maven/pom.xml -Dextension.version=1.0.0 \
  -Dupstream.version=1.3.3 clean verify
```

Repeat with upstream 1.2.2 under Java 8 if desired.

## Retry and recovery

- If staging fails before publication, inspect the failed job and the Central Portal first. Once the candidate exists, choose operation=resume with the same version; this uses the existing candidate and re-verifies it, never moving a conflicting tag. If candidate creation itself failed and no branch exists, use stage again.
- Do not retry an automated upload blindly: the portal may have received it even if the request failed. Use resume with upload=false for a downloadable signed bundle if a new upload is not needed. If an existing deployment was uploaded successfully, publish that deployment and finalize using its staging run ID. If the run failed after storing the signed bundle/tag, finalization can still use that completed run's artifact.
- If the candidate's actual source must change, stop and review the release manually. Never force-move an existing release tag or replace an already-published version.
- Finalize before the staging artifact expires (30 days); retain a secure copy of the signed bundle and provenance manifest. If the artifact is lost or expires, verify publication and reconcile release metadata manually rather than bypassing the checks.
- If the token cannot create a candidate/tag or advance a protected main branch, correct permissions or use an explicitly reviewed recovery change. Do not disable required security controls silently.

## Dry run (no credentials)

The Release dry run workflow tests version synchronization, detached release commit creation, local Git remote/tag operations, development advancement, refusal of unexpected source changes, CI gates and publication-verification failure cases. On a SNAPSHOT it prepares a local stable commit with the same transformation, never pushes it, and on an actual candidate it validates that exact commit. It uses a disposable GPG key, executes the Maven test/coverage gate, builds and signs all four artifacts, checks the ZIP, and compares independently built binary, sources and Javadoc JARs. The artifact is explicitly NOT FOR PUBLICATION. No production secrets, remote tags, or Central uploads are involved.

The production workflow and its GitHub/Central network integration still require an actual authorized staging/finalization run. A successful dry run does not mean Sonatype has validated or published the release.
