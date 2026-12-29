# Secure compatibility and continuity

The update policy is **detect automatically, validate before trusting, publish deliberately**. A new package version, filter list, Google endpoint or binary is not inherently trustworthy. An unrelated compatibility change must not interrupt playback or damage a local library.

## Dependency upkeep

`.github/dependabot.yml` requests weekly update proposals for the actual Gradle project (`/`, including `gradle/libs.versions.toml`), desktop Cargo crate (`/desktop`, including `Cargo.lock`) and GitHub Actions (`/`, including `.github/workflows/`). The days are staggered and the number of open version-update PRs is capped. Updates are intentionally not grouped into a broad catch-all, so regressions can be attributed to one proposal.

`.github/workflows/dependency-review.yml` checks newly introduced known vulnerabilities at moderate severity or higher, including runtime, development and unknown dependency scopes. It runs only for pull requests with read-only permissions; the action is pinned to the official v5.0.1 commit. It has no release or signing step and does not post comments. It complements build/tests, not replaces them.

Maintainer setup, after review and merge to the repository's default branch:

1. Enable GitHub Dependency Graph, Dependabot alerts and Dependabot security updates in repository settings. Website settings are deliberately not changed by these files. Gradle security-update coverage requires [submitting the resolved dependency graph](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories#gradle) with the dependency submission API; version updates can work without it. A dependency submission workflow would need separately reviewed write permission on the trusted default branch, never secret access on fork PRs.
2. Require passing dependency review and normal Android/Linux/Windows tests before merging. Do not auto-merge update PRs or bypass branch protection. Review changes to dependency sources, licensing, build scripts, vendored patches, native ABI, Android SDK/AGP/Kotlin compatibility and release effects. If an advisory is urgent, prioritise the tested patch instead of relaxing these gates.
3. Pin third-party CI actions to reviewed immutable commit SHAs. Maintain a reviewed `distributionSha256Sum` in Gradle's wrapper configuration; do not consider a checksum retrieved immediately from the same download host to be independent release authentication. Verify wrapper changes and new native engine releases explicitly.
4. Build and smoke-test a release through the existing unsigned/artifact-only workflows. Review release metadata and sign packages via the existing offline process. Roll out deliberately. No automated update PR is itself a release approval.

Official references: [Dependabot configuration](https://docs.github.com/en/code-security/reference/supply-chain-security/dependabot-options-reference), [supported ecosystems](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories), [dependency review](https://docs.github.com/en/code-security/how-tos/secure-your-supply-chain/manage-your-dependency-security/configure-dependency-review-action), [secure Actions use](https://docs.github.com/en/actions/reference/security/secure-use).

## Runtime boundaries

- Google Play services are maintained by the platform. For Google sign-in, use the installed official service and official OAuth consent and API contracts. Keep identity disabled when unavailable or unconfigured, without disabling guest playback. Never download replacement GMS or accept a server instruction to bypass Android security, OAuth consent, scope limits or a revoked token.
- Application code/dependencies are updated through a newly built, versioned package with verified provenance and platform signing; not by a remote script that loads arbitrary executable code into a running player. For any future remotely downloaded privacy data, use a bounded, typed, inert data format, independent release-signature validation, monotonic policy version and expiry, atomic replacement, and an embedded last-known-good fallback. Do not execute JavaScript supplied by a filter list.
- Treat user-visible external links, Google sign-in/auth tokens, signed media URLs and private browsing/session state as distinct trust boundaries. Privacy tooling must not inspect passwords or tokens, intercept TLS, rewrite signed/media/auth URLs, or interfere with authorised YouTube advertising. It must retain normal login and playback and use explicit consent for nonessential data.
- Stage downloads while the previous verified release still runs. Preserve existing database/library IDs, atomic or transactional migrations where possible, and the user's choices at the install/restart boundary. Failed, incomplete, corrupt, stale or unauthenticated updates must not replace a working version. Never force a mid-playback app restart. Network outages still make uncached remote media unavailable; local/offline functionality remains the fallback.
- Collect no secrets, token contents, personal URL query strings, browsing history or account identifiers in diagnostics. Never add release keys or real OAuth user credentials to tests or CI logs.

## Compatibility regression gates

Existing Linux/Windows workflows already run `cargo test --release --locked` and package/start the native application. Keep this broad coverage. Android pull-request and production workflows use explicit test-class allowlists. Both phone and TV suites include `AppUpdaterTest`, `NoticesTest` and `ExternalLinkPrivacyTest`; the phone suite also runs `TransferTest` (authenticated local pairing and replay regression). When adding other privacy or authentication tests, extend the appropriate allowlists. The non-deploying pull-request workflow also runs the dependency-free native identity state-machine tests with `cargo +stable test --locked --offline --manifest-path native/identity-core/Cargo.toml`; the crate is an isolated foundation, not a production OAuth implementation. Tests should use synthetic data and mock/local services, not real user tokens or live unaudited auth traffic.

Minimum test cases for a future production privacy/sign-in/filter-update rollout:

| Component | Cases that must be tested before publishing |
| --- | --- |
| External-link policy | Idempotent cleaning; tracking parameter allowlist; unknown, signed, OAuth and media URLs unchanged; malformed inputs unchanged/rejected; functional duplicate parameters and encoded keys preserved. |
| Account/session | Guest offline playback; unavailable or old GMS; consent cancellation, state/nonce mismatch, revoked credentials, expired tokens, account switch; tokens never enter logs or links. |
| Updates | Correct package, platform and signer; bad digest/signature; redirect or URL trust-boundary failure; interrupted/truncated/oversized response; stale version; failed install/read-only storage; playback and library unaffected. |
| Policy data | Unknown key, rollback, expiry, malformed syntax, excessive size/count, rejected rules and interrupted atomic replacement. |
| Low resources | Background checks do not block UI/main thread; bounded memory, time and retries; offline startup; resume from a failed sync without loops. |

## Rattle verification experiment (not a production dependency)

[Rattle upstream](https://github.com/anthropics/rattle) describes a research preview; it currently supports x86-64 Linux without glibc. Its formal proofs apply to the specified MIR model and backend on the supported target, with trusted components and assumptions, not arbitrary program semantics, external libraries, network services, Android/Windows binaries or every real-world failure. The upstream README warns that the toolchain has not been security audited and should not be deployed or used to verify untrusted or malicious code. The [compiler build instructions](https://github.com/anthropics/rattle/blob/main/rattle/README.md) call for substantial compute and several hours to build; it is not suitable for a required short-lived CI check on standard runners.

A bounded research project when a suitable isolated environment is available:

1. Define a pure deterministic policy with finite typed inputs: `LinkKind` (ordinary, signed, media or authentication), `TrackingKey` (known, other), and `Decision` (preserve or strip). Keep network, FFI, crypto, browser and application integration outside the experiment.
2. Specify invariants before writing code: every non-ordinary class stays `preserve`; `other` is always `preserve`; only `ordinary` with a known tracking key can be `strip`. Add progress/termination and memory safety contracts within the supported toolchain.
3. Pin and independently review an upstream compiler revision; build it in an isolated x86-64 Linux research worker that has no repository signing secrets or production credentials. Never run untrusted pull-request code using this preview. Run proof checking on the authored model and test all finite cases against equivalent Rust policy fixtures, including deliberately falsified proof contracts to demonstrate failure.
4. Record the exact toolchain revision, proof scope, assumptions and differential result before claiming any verified component. Run the ordinary Rust implementation's real Android/desktop tests independently; a proof of a model cannot certify the production translation or platform adapters.

No Rattle executable, proof artifact, required Rattle CI or runtime dependency is introduced here. No formal verification result is claimed. The Rust/Kotlin production code remains independently testable on the current target matrix.
