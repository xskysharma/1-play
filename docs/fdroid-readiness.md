# F-Droid readiness candidate

This is a development candidate based on the 1-play 3.0.9 UI candidate, not a listed app or a verified F-Droid release.

## Build profiles

Use OpenJDK 21, Android SDK 37.2, Build Tools 37.0.0 and the checked Gradle wrapper from the same source revision. Gradle 9.9.4 distribution SHA-256 is pinned to the value verified at the official distribution checksum URL; CI compares the pin against that published value.

```sh
# F-Droid phone or tablet; artifact is unsigned.
./gradlew --no-daemon -PfdroidBuild=true -PunsignedForOfflineSigning :app:assemblePhoneRelease
# F-Droid Android TV; separate existing application ID.
./gradlew --no-daemon -PfdroidBuild=true -PunsignedForOfflineSigning :app:assembleTvRelease
# Keep ordinary GitHub builds as before (no F-Droid property).
./gradlew --no-daemon -PunsignedForOfflineSigning :app:assemblePhoneRelease :app:assembleTvRelease
```

Outputs retain the existing task names and paths:
- Phone: `app/build/outputs/apk/phone/release/app-phone-release-unsigned.apk`, ID `app.bbmtube.player`.
- TV: `app/build/outputs/apk/tv/release/app-tv-release-unsigned.apk`, ID `app.bbmtube.tv`.

Use a clean build directory for each profile. In F-Droid mode, the ML Kit dependency and its source adapter are not selected; original caption tracks remain. The alternative translation adapter reports unavailability instead of displaying original captions as a translation. The manifest removes the install-packages permission and install-result receiver; app updater entry points, including queued work from an earlier installation, are disabled. yt-dlp app-level automatic and manual executable updates are disabled, old self-updated yt-dlp code is replaced by the APK's bundled archive before first engine use, and remote executable components and plugin directories are disabled. UI labels identify those limits. Imported update settings cannot re-enable them. Normal GitHub builds retain the existing translation and update behavior.

## Outstanding source and binary verification

F-Droid maintainers build from source; a tagged repository, source license and Maven coordinate alone do not prove every dependency is free or reproducible.

1. The app's root LICENSE is GPLv3; preserve original MIT notices, Inter OFL and other asset/license attribution. Inspect all direct and transitive Android dependencies. In particular, youtubedl-android `library` and `ffmpeg` 0.18.1 contain prebuilt Python/FFmpeg/QuickJS components; document exact corresponding source and reproduction recipe. Verify NewPipeExtractor JitPack source identity. Do not use broad scanner ignores to bypass non-FOSS or unknown-provenance binaries.
2. The tracked `app/src/main/res/raw/ytdlp` is a Python zipapp, not plain source: yt-dlp 2026.12.12 with yt-dlp-ejs 0.9.0. Its SHA-256 is `64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf`, checked against [the corresponding upstream release checksum](https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12/SHA2-256SUMS). That authenticates the pinned bytes from the release but is **not** independent source reconstruction. F-Droid build recipe must rebuild this archive from pinned yt-dlp and yt-dlp-ejs sources, including the JS solver build, or obtain maintainers' explicit approval of a trusted FLOSS artifact. Document exact source commits, dependencies, tools and hashes before submitting.
3. Inspect both runtime dependency graphs, merged manifests, APK contents and native library provenance; run both distribution behavior tests. The candidate's separate F-Droid CI runs both device builds in F-Droid and normal modes; no release or uploaded APK is produced by that workflow. A clean F-Droid build server reconstruction and device tests are still required.
4. Resolve any F-Droid anti-features transparently: online content depends on YouTube (likely `NonFreeNet`); also review optional third-party APIs and account data behavior. No claim is made that F-Droid has approved the app.
5. Distinct application IDs and branding must meet the fork policy. The existing IDs continue for now; verify that they are not already owned by another project. Explain 1-play-specific functionality (local device pairing, independent TV UI, media controls, local library) to reviewers.

## Submission and signatures

Phone metadata starts at `fastlane/metadata/android/en-US/`. The icon is a 512px PNG conversion of the existing Android launcher artwork; the two phone screenshots are existing 3.0.8 settings and 3.0.7 link-dialog captures without third-party video thumbnails, converted to PNG without EXIF. They are not evidence of a tested F-Droid-profile APK and should be refreshed from the final verified build before inclusion. Prepare a separate TV fdroiddata metadata recipe if maintainers agree to include it. Do not set the current version to an unreleased candidate or submit an unverified tag.

For seamless upgrades to existing GitHub installations, retain the upstream signing certificate only by publishing a separately named, matching **F-Droid-profile** APK built from the eventual source tag using the documented property, signed by the existing key in the normal offline signing workflow. Independently reproduce its unsigned build and compare with the signed APK using F-Droid reproducibility tools. Only if the comparison succeeds should fdroiddata use the matching `Binaries` (or build-specific `binary`) URL and verified `AllowedAPKSigningKeys` certificate fingerprint. Never submit the ordinary GitHub APK as the F-Droid binary: the builds differ. Never publish or share signing secrets.

If reproducibility fails, F-Droid's own signing key generally will not update an installation signed by a different upstream key even when IDs match. Discuss a separate suffix/application ID or documented export/import migration before changing packaging; do not silently change IDs or ask users to uninstall without a backup.

Once those checks pass, prepare phone and TV build blocks with the exact versionCode, versionName and commit, `subdir: app`, device-specific Gradle task/flavor, and `-PfdroidBuild=true` plus `-PunsignedForOfflineSigning` build flags. Inspect the exact rendered recipe using `fdroid lint`, `fdroid rewritemeta` and `fdroid build`, then request review through fdroiddata. No paid registration or server is required; listing is subject to volunteer review.

Official documentation: [Inclusion policy](https://f-droid.org/docs/Inclusion_Policy/), [Quick submission guide](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/), [Build metadata](https://f-droid.org/docs/Build_Metadata_Reference/), [Reproducible builds](https://f-droid.org/docs/Reproducible_Builds/).
