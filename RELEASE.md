# Creating an unsigned release

    mvn clean package

This command will create the release repository ZIP file in
`io.github.nbauma109.decompiler.repository/target/enhanced-class-decompiler-<version>.zip`

# GitHub release signing

Public build instructions remain unsigned.
Signed release builds are intended to run from GitHub Actions on tagged releases.

The release workflow signs plugin and feature JARs only when the repository signing secrets are configured.
If no signing secrets are configured, it falls back to an unsigned release.
If only part of the signing configuration is present, the workflow fails fast.

Configure these GitHub repository secrets:

1. `PAT_TOKEN`: personal access token used by `update-pull-requests.yml`, `update-eclipse-p2.yml` and `merge.yml`, so that what they push or open starts the checks of the pull request, and so that the pull requests which change workflows can be merged.  The release workflow does not need it: it makes the release with the token of the workflow and dispatches the workflows which follow it (a dispatch made with that token starts them, but a release does not).
2. `ECD_SIGNING_KEYSTORE_BASE64`: Base64-encoded contents of the keystore file.
3. `ECD_SIGNING_STORETYPE`: `PKCS12`.
4. `ECD_SIGNING_ALIAS`: Alias of the signing key inside the keystore.
5. `ECD_SIGNING_STOREPASS`: Keystore password.
6. `ECLIPSE_MARKETPLACE_USERNAME`: Eclipse Foundation account username or e-mail used to manage the marketplace listing.
7. `ECLIPSE_MARKETPLACE_PASSWORD`: Eclipse Foundation account password for the above account.
8. `ECD_DEPLOY_KEY`: private key of a deploy key of this repository, with write access, used by the **Increment version** workflow to push the version commit and its tag (a push over SSH starts the workflows of the tag, and the key gives no access to any other repository).

Secrets 6 and 7 are used by the **Update Eclipse Marketplace** workflow, which runs automatically after each release is published and updates the version field on the marketplace listing.

Examples for `ECD_SIGNING_KEYSTORE_BASE64`:

Linux / macOS:

    base64 -w 0 path/to/ecd-signing.p12

Windows PowerShell:

    [Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\path\to\ecd-signing.p12"))
