# Releasing

## Publishing a release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add the changes to `CHANGELOG.md` and to `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
3. Commit, then tag and push the tag:
   ```sh
   git tag v0.3.0
   git push origin v0.3.0
   ```
4. The `Release` workflow builds the APK and attaches it, with a `SHA256SUMS` file, to a new GitHub release in the same repository.

## Signing

The release build is signed only when these environment variables are set. In GitHub Actions they come from repository secrets:

| Secret | Contents |
| --- | --- |
| `DROIDLUX_KEYSTORE_BASE64` | The keystore file, base64-encoded (`base64 -w0 release.jks`) |
| `DROIDLUX_KEYSTORE_PASSWORD` | Keystore password |
| `DROIDLUX_KEY_ALIAS` | Key alias |
| `DROIDLUX_KEY_PASSWORD` | Key password |

To create a key on Windows, run the small window in `scripts/signing-key.ps1`. It creates the key outside the repository, copies each value for the GitHub secrets, and can set up signed local builds:

```powershell
powershell -STA -ExecutionPolicy Bypass -File scripts\signing-key.ps1
```

On other systems, use keytool directly:

```sh
keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias droidlux
```

Keep the keystore and its passwords private and backed up. An update can only be installed over an existing install if it is signed with the same key. Never commit the keystore to the repository.

Without the secrets, the workflow publishes the debug build, so a release can still be installed for testing.

For a local signed build, set `DROIDLUX_KEYSTORE` to the keystore path, set the three other variables, and run `./gradlew :app:assembleRelease`.

## Publishing your own fork

Forks are welcome under the Apache License 2.0. Before you distribute a fork:

- change `applicationId` in `app/build.gradle.kts` (for example `io.github.yourname.droidlux`) and the application name in `app/src/main/res/values/strings.xml`, so it can be installed alongside DroidLux and is not mistaken for it;
- sign it with your own key;
- keep the `LICENSE` and `NOTICE` files and state that your version is modified.

Releases made by the workflow in your fork are published in your fork only.

## F-Droid

`metadata/dev.droidlux.yml` is a draft build recipe for the [fdroiddata](https://gitlab.com/fdroid/fdroiddata) repository. Before submitting it, review these points with the F-Droid maintainers:

- **proot binaries.** `scripts/fetch_proot.py` downloads prebuilt proot, talloc and libandroid-shmem from Termux's package repository and checks their SHA-256 sums. F-Droid generally requires native code to be built from source, so the recipe may need a step that compiles proot (GPL-2.0, github.com/termux/proot) with the NDK instead.
- **JitPack.** The Termux terminal library is fetched from jitpack.io. F-Droid accepts JitPack in some cases, but may ask for the library to be built from source or vendored.
- **Downloaded code.** The application downloads Linux systems and runs them. This is expected to carry the `NonFreeNet` anti-feature only if a non-free service is required, which is not the case; the image servers are public mirrors of free software.
