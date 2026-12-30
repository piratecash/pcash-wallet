# P.CASH Terminal-Wallet Release

This document describes the release process for `P.CASH` app.

### 1. Prepare dependent libraries

#### 1.1. Update Checkpoints

* `BitcoinKit`
* `BitcoinCashKit`
* `LitecoinKit`
* `DashKit`

#### 1.2. Update coins dump in `MarketKit`

Initial coins dump `json` file should be updated to latest state of backend.

### 2. Update URL for Guides and FAQ

* In case there are changes in Guides and FAQ repositories, update their URL's by new tags.

### 3. Update README file

* Check and update 'Supported Android Versions' section if needed

### 4. Prepare Release Version

* Make sure everything intended for the release is merged into `master` via feature-branch pull requests.
* Increment version code.
* Increase version name.

### 5. Set repository tag

* Create tag for current version.

### 6. Build and sign apk file

Build the release APK from the tagged commit:

```
./gradlew clean :app:assembleRelease
```

The `release` build type has no signing configuration, so the output is
`app/build/outputs/apk/release/p.cash.apk`. Sign it with the release keystore
(`apksigner` ships with Android SDK build-tools; zipalign is already done by Gradle):

```
apksigner sign --ks <path-to-keystore> \
    app/build/outputs/apk/release/p.cash.apk
```

For F-Droid reproducible builds (including building in F-Droid's exact environment) see [FDROID.md](FDROID.md).

### 7. Upload Build to Google Play

* Upload apk to `Google Play Console`.

### 8. Create Release in GitHub Repository

* Create a new `Release`, add the changelog and upload `p.cash.apk`. Make a note in the changelog if the 'Supported Android Versions' value changed.
* Sign the APK and its SHA-256 checksum as described in [RELEASE_SIGNING_AND_VERIFICATION.md](RELEASE_SIGNING_AND_VERIFICATION.md).
* Upload `p.cash.apk.asc`, `p.cash.apk.sha256`, and `p.cash.apk.sha256.asc` under the release's `Assets` section.

### 9. Make sure P.CASH Wallet is 'Reproducible'

* After apk is uploaded to Google Play make sure that new version of P.CASH Terminal-Wallet is 'Reproducible' in WalletScrutiny.

### 10. F-Droid Release

* See [FDROID.md](FDROID.md) for F-Droid reproducible build instructions and metadata configuration.

## macOS desktop release

Use an Apple Silicon Mac with macOS 15+, Xcode, JDK 21, Python 3, a Developer ID Application
identity and the existing desktop GPG key. The current native dependency set supports arm64 on macOS.
Keep the signing team and bundle identifier `cash.p.terminal` stable across releases. A change of team
requires an explicit data migration plan. If multiple signing identities are available, set
`MACOS_SIGN_IDENTITY` or `MACOS_TEAM_ID` locally.

Use a validated notarytool Keychain profile. The default name is `corsa-notary` on the maintainer's
Mac. To select a different profile set `MACOS_NOTARY_PROFILE`. To create one, run
`xcrun notarytool store-credentials PROFILE --apple-id EMAIL --team-id TEAM_ID` and enter an
app-specific password only at the prompt. Never commit credentials or a keystore.

A failed signing step stops before upload and leaves the existing distribution in place.

For a tagged release, check out the intended commit and run both commands from the repository root.
The build script archives HEAD. The signing script uses the existing `GPG_KEY_ID` default or override.

```sh
./tools/build-desktop.sh --apple
./tools/sign-desktop.sh --apple
```

For a local build **including uncommitted changes**, `make release-notarize-macos` runs the same two
steps with `PCASH_APPLE_WORKTREE=1` for the build. Both workflows send only the signed app ZIP to
[Apple's notary service](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution).
The app, JDK, native code in JARs, standalone libraries and Tor are signed before submission.
The build waits for acceptance, staples the ticket and verifies the repacked ZIP with codesign, stapler
and Gatekeeper. Submission records are in `desktopApp/build/outputs/notary-*/`. A previous macOS
distribution is saved under `previous-macos.*/` with its matching signatures.

Distribute the following four files from `desktopApp/build/outputs/desktop/macos-arm64/` only
after both commands succeed. Re-run the signing step if GPG fails. Never reuse signatures from an earlier ZIP.

- `p.cash-apple-arm64.zip`
- `p.cash-apple-arm64.zip.asc`
- `p.cash-apple-arm64.zip.sha256`
- `p.cash-apple-arm64.zip.sha256.asc`

### Local Developer ID signature cache

The signing script caches verified native libraries and helpers in
`~/Library/Caches/cash.p.terminal.signing/<Team ID>/<certificate fingerprint>/`.
Each file is saved immediately after verification, so a failed run can resume by
rerunning the same build command. The first run may require many separate Keychain
approvals. Keychain access controls remain unchanged. No passwords, private keys or
wallet data are stored here.

The code signature binds the native file's original name and SHA-256 input digest
to a versioned identifier. Each cache hit is copied into a private staging directory
and verified for every architecture against that identifier, the exact certificate,
the Apple Developer ID chain and Team ID. A changed input, signing policy or certificate
requires a new signature. Invalid signatures are discarded. The cache is disposable.
Use `PCASH_MACOS_SIGN_CACHE=0 make release-notarize-macos` to skip both reads and writes.

The Java runtime bundle (including its main executable), Tor and P.CASH.app still get
fresh signatures. Notarization, stapling and both GPG signatures run on each release.
Run `python3 tools/desktop/test-signing-cache.py` on macOS to test reuse, invalidation
and interruption with temporary ad hoc code signatures without accessing personal keys.

### Protected storage and upgrades

Close the old app and verify a restorable backup before the first launch. On macOS 15+ the
[App Group containers](https://developer.apple.com/documentation/xcode/accessing-app-group-containers)
provide system-managed access control. The signed app resolves both paths via Foundation after checking
the process signature, identifier, team and entitlements. JVM home settings cannot redirect this migration.

- The existing `~/Library/Application Support/p.cash` directory is swapped atomically with a
  compatibility symlink on APFS. The new data directory is `p.cash` inside `TEAM_ID.cash.p.terminal`.
  The directory move includes SQLite WAL and SHM files. It does not create a plaintext copy.
- Tor state moves into the separate `TEAM_ID.cash.p.terminal.tor` group. The bundled Tor executable
  receives only this second entitlement. Account for both containers when restoring backups.
- A locked legacy wallet, a conflicting profile, unexpected links, special files, inaccessible storage
  or an unsupported cross-volume move stop startup. Close old instances and investigate both locations.
  Never delete a missing link's target or create an empty wallet to force migration.
- The development JVM and ordinary Gradle/CI macOS builds use `~/Library/Application Support/p.cash-development`.
  They must not be used as distribution builds. Windows, Linux and Android paths are unchanged.
- The app does not request Full Disk Access. Access by other processes depends on macOS permissions,
  including user grants and Full Disk Access. This control complements wallet encryption.

Run `make test-macos-storage` for APFS migration and lock tests. After building, run
`bash tools/desktop/test-protected-app.sh` to check two launches of a separately signed probe
using a synthetic marker and separate App Groups. The probe never starts the wallet UI.
