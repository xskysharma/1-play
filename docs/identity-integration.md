# Official identity and privacy integration (implementation gate)

This is a release plan, not a new working Google sign-in. The dependency-free Rust
crate at `native/identity-core` is an isolated, testable lifecycle foundation.
It performs no networking, does not hold or verify secrets, and is not wired into
the shipped application. Guest playback and local libraries retain their existing
behaviour. Neither Rattle nor a private reimplementation of Google Mobile Services
is required to use Google's official authentication APIs.

## Existing account paths and migration risk

- Android's `data/account/AccountRepository.kt` uses YouTube's own TV application's
  OAuth identity, undocumented account endpoints and a separate browser-cookie
  session. Its `KeystoreSecureStore` encrypts those credentials in Android's
  no-backup directory.
- Desktop's `desktop/src/api/auth.rs` similarly uses the TV application's identity,
  and writes token/session JSON into the local database. `api/web.rs` persists
  browser-cookie sessions in the database and can write a cookie file. These paths
  are **not** an official third-party OAuth integration or an OS credential vault.
  Access to the desktop data directory may expose reusable account credentials.
- Do not copy an existing credential, cookie, stored session, account identity,
  or embedded client credential into a new official sign-in service. Do not add
  new uses or forwarding of legacy credentials. The isolated Rust foundation does
  not implement the existing account flow. The companion UI changes disclose the
  legacy connection and stop recommending cookie import after refused sign-in.
  The legacy Android WebView is unchanged in this patch and must be replaced,
  rather than extended, before official account integration ships. Use Guest
  if Google refuses access.
- A reviewed migration must warn users, provide a voluntary new connection with
  fresh consent, and retire the legacy integration rather than silently relabel it
  as official. Offer an explicit sign-out/revoke and local credential removal path;
  account for historical database/WAL/backup copies when planning removal. Preserve
  local user-created playlists and preferences; delete protected Google API data as
  required by the applicable consent and retention policies. Never promise that
  deletion can erase previously copied credentials.

## Prerequisites (owner-controlled Google Cloud project)

1. Create a Google Cloud project controlled by the 1-play developer. Configure app
   branding, public privacy policy, terms, support contact and audience/test users.
   Keep development/testing and production credentials separate. Complete Brand
   Verification and any other applicable verification before production.
2. Register the correct OAuth application types in that project, using actual
   release signing identities. OAuth client IDs for installed apps identify the
   client; do not treat a publicly distributed client secret as confidential, or
   place any true server secret, signing key, token, or cookie in source control.
3. Review the **entire** application against Google OAuth/User Data policies and
   YouTube API policies before enabling any YouTube API integration. Approval for
   authentication does not grant approval for access to YouTube data.
4. Keep OAuth disabled until the registered client, applicable production release
   review, real platform provider and secure credential vault are available. An
   update server or remote filter list must never enable an unreviewed auth path or
   substitute a new OAuth client.

| Platform | Official mechanism and registration |
| --- | --- |
| Android phone/tablet | Credential Manager with Google ID provider and Google Play services where supported. Register Android OAuth client for `app.bbmtube.player` with its actual signing certificate SHA-1 fingerprint; register separate debug variant/client as needed. Use the associated Web/server client ID as the Credential Manager ID-token audience where appropriate. Validate ID tokens using Google's documented validation and a trusted verifier; use a verified backend if creating application server sessions. |
| Android TV | Register a TVs and Limited Input Devices OAuth client; use Google's documented Device Authorization flow with only supported, reviewed scopes. Present the provider's verification URL/user code, respect interval, `slow_down`, cancellation, denial and expiration. No impersonating a TV application's credentials. Register the actual TV package `app.bbmtube.tv` for any Android SDK-based identity flow separately. |
| Windows and Linux | Desktop OAuth client; authorization code flow in the system browser with PKCE S256, unpredictable request state and a loopback redirect bound to a local interface. Accept a single correlated callback with timeout, validate state and exact redirect, then close listener. Do not use WebView cookie extraction, out-of-band copy/paste codes or the Android loopback flow. |

Reference: [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation),
[Google Android authorization](https://developer.android.com/identity/authorization),
[TV device flow](https://developers.google.com/identity/protocols/oauth2/limited-input-device),
[desktop OAuth](https://developers.google.com/identity/protocols/oauth2/native-app),
[loopback restrictions](https://developers.google.com/identity/protocols/oauth2/resources/loopback-migration),
[Google OIDC](https://developers.google.com/identity/openid-connect/openid-connect),
[production OAuth policies](https://developers.google.com/identity/protocols/oauth2/policies),
[authentication branding and verification](https://developers.google.com/identity/verification/authentication-policy-compliance).

## Identity vs. YouTube permissions

Initial sign-in is identity only (the necessary OpenID Connect identity scopes).
User data authorization is a separate, explicit feature action; on Android use
Google's `AuthorizationClient`, not a reused identity token. Request only the
minimum official OAuth scopes permitted for the specific documented API operation,
and honor partial grants and revoked permissions. Sensitive/restricted scopes
may require Google's scope verification and security assessment.

Official YouTube Data API can support some subscriptions, playlists, ratings,
comments and other documented operations, subject to quotas, permissions and
compliance. It does not expose the full watch history and Watch Later lists.
Do not replace missing official functions using undocumented account endpoints.
An identity credential or Data API access token must never reach an extractor,
advertising filter, stream resolver, browser-cookie connector or unsupported host.
The current project's ad-free playback, background playback and download features
require a whole-app compliance review: separating modules does not make prohibited
API-client behaviour permissible.

References: [YouTube Data API authorization](https://developers.google.com/youtube/data/guides/authentication),
[unsupported playlist data](https://developers.google.com/youtube/data/reference/rest/v3/playlistItems/list),
[YouTube developer policies](https://developers.google.com/youtube/terms/developer-policies),
[Google scope verification](https://developers.google.com/identity/protocols/oauth2/production-readiness/sensitive-scope-verification).

## Security and resilience contract for native adapters

- Use the official release-appropriate Android SDK dependencies and platform APIs.
  Keep Android Play services upgrades under Google's supported OS update mechanism;
  detect unavailability and keep Guest usable. Manage app SDK updates with reviewed,
  pinned build dependencies and tested releases, not live code downloads.
- OS-backed vault on each device: scoped Android Keystore encryption with no-backup
  storage, Windows Credential Locker, Linux Secret Service. If secure storage is
  unavailable or unusable, keep official identity disabled; never fall back to
  plaintext SQLite, preferences, logs, command lines or files.
- Validate the credential according to the protocol before notifying the lifecycle
  module: issuer, intended audience, signature, expiration and nonce (as applicable);
  verify OAuth state, redirect and PKCE at the native adapter. Associate all API
  grants with the same verified subject, not an email or display name. Use a vetted
  client/library and never implement custom token-signing or cryptography.
- Keep one serialized state owner per account flow; cancel background requests on
  account changes. Refresh only where necessary, single-flight, with bounded
  retry/backoff and no endless authentication loop. Stop credential use on expiry,
  revocation or failure; distinguish retryable service failure from invalid grants.
  Local state and playback must not depend on login or refresh. No forced login,
  forced restarts or claim of guaranteed third-party availability.
- Sign-out should invalidate sessions and clear local credentials; present the
  provider's revocation control and support deletion/export requests. Store
  Google-authorized data separately with applicable retention and consent controls;
  never include credentials or data from private mode in backups/sync.
- Official sign-in must have a separately scoped HTTP client/allowlist. Authenticator
  URLs and payloads bypass filtering, query rewriting, proxies that expose
  credentials, TLS interception and diagnostic capture.

[Google OAuth security best practices](https://developers.google.com/identity/protocols/oauth2/resources/best-practices).

## Implemented now: a secret-free readiness/session state machine

The Rust foundation models the platform-specific flow, fail-closed release and
availability prerequisites, independent identity and YouTube-data consent,
deadline/credential expiry, cancellation, account changes, private mode and
stale callback rejection. Its inputs are local trusted-configuration facts and
results from a future native adapter. In-process attempt IDs are not security
nonces; they must not enter an OAuth request or persist across restarts.

This foundation grants no real account access, validates no actual credential,
stores no tokens and makes no API requests. It cannot prove release compliance
or verify an adapter. Illustrative unit command:

```sh
cargo test --locked --offline --manifest-path native/identity-core/Cargo.toml
```

Remaining work before any rollout: credential/consent configuration, policy
review, a verified official adapter on each target, secure-storage and network
threat modelling, actual account flows in a dedicated development environment,
explicit-reconnect migration and full device/low-memory/offline regression testing.
