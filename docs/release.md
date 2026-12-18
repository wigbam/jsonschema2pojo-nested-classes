# Release procedure

The release pipeline uses a signed repository-layout ZIP and the official Central Portal user-managed upload API. It does not publish automatically. There is deliberately no OSSRH staging configuration or direct automatic deployment. See https://central.sonatype.org/publish/requirements/ and https://central.sonatype.org/publish/publish-portal-api/.

## Dry run (no credentials)

The Release dry run workflow uses the exact POM version for a release (or temporarily substitutes a non-snapshot candidate for a development snapshot), creates a disposable GPG key on the runner, runs the normal Maven tests and coverage gate, builds sources and Javadoc, signs all four artifacts, and verifies the bundle. The resulting ZIP is explicitly **not for publication**. The private key is destroyed; it is not included in the bundle.

## Prepare a real release

1. Confirm all CI, consumer, compatibility, CodeQL and release dry run jobs are green on the intended release commit. Review any open security alerts and unresolved limitations.
2. Update the root POM and documentation to the agreed stable version (first release: 1.0.0). Commit to main, then create an annotated tag `v1.0.0` pointing to that commit. CI must pass on that exact commit.
3. In repository Settings > Environments, create `maven-central`, restrict deployments to main, and configure required reviewers if available. Add environment secrets `GPG_PRIVATE_KEY` (ASCII-armored private signing key), `GPG_PASSPHRASE`, `CENTRAL_USERNAME` and `CENTRAL_PASSWORD` (Central Portal token username/password, not your GitHub password). Central credentials are needed only for automated upload. Never commit them or paste them in chat.
4. Publish the signing public key to a Central-supported key server and verify it is retrievable. Keep the private key in a secure backup.
5. On the main branch manually run **Stage Maven Central release**, specifying the existing tag. Set upload=false for a signed downloadable bundle only, or upload=true for user-managed staging. The workflow checks the tag/POM match, main ancestry and successful workflows on the exact commit, signs, verifies and assembles the ZIP. The release key is imported into an isolated runner keyring and removed afterward.
6. Review the deployment in https://central.sonatype.com/publishing/deployments. For upload=false, upload the signed ZIP manually. Wait for validation, inspect the coordinates and then click Publish only if satisfied. Do not retry uploads blindly; first check whether a deployment already exists.
7. Verify artifact resolution from Maven Central using a clean local repository and run the Maven consumer with the released version. Create a GitHub release for the tag and restore the next development snapshot on main.

A successful local bundle check does not imply Sonatype has validated or published the release. Maven Central releases are immutable. Never use a disposable dry-run key or bundle for publication.
