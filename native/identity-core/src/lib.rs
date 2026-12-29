//! Offline identity lifecycle, not an OAuth implementation or an authorization boundary.
//!
//! A future platform adapter must perform Google's official authentication, verify the
//! returned credentials and hold every secret in an OS credential vault. This crate
//! handles only local readiness, user consent intent, expiration and stale completions.
//! Its state is deliberately non-serializable: do not restore OAuth attempts after a
//! process restart or reuse attempt IDs as OAuth state, PKCE verifiers or OIDC nonces.
#![forbid(unsafe_code)]

/// A supported platform and the only official flow selected for it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Platform {
    AndroidPhone,
    AndroidTv,
    Windows,
    Linux,
    Other,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Flow {
    AndroidCredentialManager,
    TvDeviceCode,
    DesktopBrowserPkce,
}

impl Platform {
    pub const fn flow(self) -> Option<Flow> {
        match self {
            Self::AndroidPhone => Some(Flow::AndroidCredentialManager),
            Self::AndroidTv => Some(Flow::TvDeviceCode),
            Self::Windows | Self::Linux => Some(Flow::DesktopBrowserPkce),
            Self::Other => None,
        }
    }
}

/// Inputs from a trusted native adapter and reviewed build configuration, never
/// from a downloaded filter list, an arbitrary service or a user-entered OAuth ID.
/// All flags default to false; official sign-in is disabled by default.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Requirements {
    pub own_registered_client: bool,
    pub authentication_release_approved: bool,
    pub provider_available: bool,
    pub secure_vault_available: bool,
    pub youtube_data_release_approved: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Blocked {
    UnsupportedPlatform,
    MissingOwnedClient,
    AuthenticationReviewRequired,
    ProviderUnavailable,
    SecureVaultUnavailable,
    PrivateMode,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Readiness {
    Ready(Flow),
    Blocked(Blocked),
}

impl Requirements {
    pub fn readiness(self, platform: Platform) -> Readiness {
        let Some(flow) = platform.flow() else {
            return Readiness::Blocked(Blocked::UnsupportedPlatform);
        };
        if !self.own_registered_client {
            return Readiness::Blocked(Blocked::MissingOwnedClient);
        }
        if !self.authentication_release_approved {
            return Readiness::Blocked(Blocked::AuthenticationReviewRequired);
        }
        if !self.provider_available {
            return Readiness::Blocked(Blocked::ProviderUnavailable);
        }
        if !self.secure_vault_available {
            return Readiness::Blocked(Blocked::SecureVaultUnavailable);
        }
        Readiness::Ready(flow)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Intent {
    SignIn,
    ReadYouTubeData,
    WriteYouTubeData,
}

/// Represents what the platform adapter reports Google actually granted, not
/// what was requested. No tokens, profile identifiers or personal data belong here.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Granted {
    pub identity: bool,
    pub youtube_read: bool,
    pub youtube_write: bool,
}

/// Internal, process-local correlation ID; not OAuth's unpredictable state.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AttemptId(u64);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Attempt {
    pub id: AttemptId,
    pub flow: Flow,
    pub intent: Intent,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct Pending {
    attempt: Attempt,
    deadline: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct Session {
    id: AttemptId,
    permission: Granted,
    // Earliest expiry of the relevant, verified credentials on monotonic clock.
    expires_at: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StartError {
    NotReady(Blocked),
    AuthorizationReviewRequired,
    SignInRequired,
    InvalidDeadline,
    IdExhausted,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Completion {
    Connected,
    PermissionDenied,
    StaleOrExpired,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Status {
    Guest,
    Private,
    Authorizing(Intent),
    Connected(Granted),
}

/// Call only on one serialized state owner (the native adapter dispatches outcomes
/// to it). Time arguments are process-local monotonic seconds, not wall-clock time.
/// An unexpected backward clock fails closed. Guest playback never depends on this.
pub struct Identity {
    platform: Platform,
    requirements: Requirements,
    private: bool,
    pending: Option<Pending>,
    session: Option<Session>,
    last_now: u64,
    next_id: u64,
}

impl Identity {
    pub fn new(platform: Platform) -> Self {
        Self {
            platform,
            requirements: Requirements::default(),
            private: false,
            pending: None,
            session: None,
            last_now: 0,
            next_id: 0,
        }
    }

    /// A configuration or availability change invalidates in-flight attempts and
    /// credential leases. The adapter separately handles any vault cleanup.
    pub fn update_requirements(&mut self, requirements: Requirements) {
        if self.requirements != requirements {
            self.clear();
            self.requirements = requirements;
        }
    }

    pub fn readiness(&self) -> Readiness {
        if self.private {
            Readiness::Blocked(Blocked::PrivateMode)
        } else {
            self.requirements.readiness(self.platform)
        }
    }

    pub fn set_private(&mut self, private: bool) {
        if self.private != private {
            self.clear();
            self.private = private;
        }
    }

    /// Local state reset only. The platform must also clear its vault on sign-out,
    /// and cancel/revoke the appropriate external grant where the user requests it.
    pub fn sign_out(&mut self) {
        self.clear();
    }

    /// Cancels an in-progress operation without removing an existing live session.
    pub fn cancel(&mut self, id: AttemptId) -> bool {
        if self.pending.is_some_and(|p| p.attempt.id == id) {
            self.pending = None;
            true
        } else {
            false
        }
    }

    /// Called with the current identity session's original sign-in ID when its
    /// adapter detects revocation. Incremental scope grants retain that ID. A
    /// delayed revoke from an earlier account cannot clear a newer sign-in.
    pub fn revoke(&mut self, id: AttemptId) -> bool {
        if self.session.is_some_and(|s| s.id == id) {
            self.clear();
            true
        } else {
            false
        }
    }

    fn clear(&mut self) {
        self.pending = None;
        self.session = None;
    }

    fn advance(&mut self, now: u64) {
        if now < self.last_now {
            self.clear();
            // Keep the high-water mark: retries on a regressed clock cannot revive
            // previous attempts or manufacture a longer credential lease.
            return;
        }
        self.last_now = now;
        if self.session.is_some_and(|s| now >= s.expires_at) {
            self.clear();
        }
        if self.pending.is_some_and(|p| now >= p.deadline) {
            self.pending = None;
        }
    }

    pub fn status(&mut self, now: u64) -> Status {
        self.advance(now);
        if self.private {
            Status::Private
        } else if let Some(p) = self.pending {
            Status::Authorizing(p.attempt.intent)
        } else if let Some(s) = self.session {
            Status::Connected(s.permission)
        } else {
            Status::Guest
        }
    }

    /// Starts an explicit user action. An incremental API authorization is not
    /// automatic on sign-in, and requires separate release approval plus a live
    /// identity lease. Replacing an attempt invalidates its previous correlation ID.
    pub fn begin(
        &mut self,
        intent: Intent,
        now: u64,
        deadline: u64,
    ) -> Result<Attempt, StartError> {
        self.advance(now);
        let flow = match self.readiness() {
            Readiness::Ready(flow) => flow,
            Readiness::Blocked(reason) => return Err(StartError::NotReady(reason)),
        };
        if now < self.last_now || deadline <= now {
            return Err(StartError::InvalidDeadline);
        }
        if intent != Intent::SignIn {
            if !self.requirements.youtube_data_release_approved {
                return Err(StartError::AuthorizationReviewRequired);
            }
            if self.session.is_none() {
                return Err(StartError::SignInRequired);
            }
        }
        let next = self.next_id.checked_add(1).ok_or(StartError::IdExhausted)?;
        self.next_id = next;
        let attempt = Attempt {
            id: AttemptId(next),
            flow,
            intent,
        };
        if intent == Intent::SignIn {
            // Signing into a different account must never inherit previous grants.
            self.session = None;
        }
        self.pending = Some(Pending { attempt, deadline });
        Ok(attempt)
    }

    /// After the adapter has validated the official response (e.g. signature,
    /// issuer, audience, expiry and nonce, OAuth state/PKCE as applicable), it may
    /// report the exact granted scopes. This function does not verify credentials.
    /// Caller must correlate an incremental response to the same account subject
    /// and report aggregate currently validated grants for that subject. Previously
    /// granted scopes not present in that report are not carried forward.
    pub fn complete(
        &mut self,
        id: AttemptId,
        granted: Granted,
        now: u64,
        expires_at: u64,
    ) -> Completion {
        self.advance(now);
        let Some(p) = self.pending.filter(|p| p.attempt.id == id) else {
            return Completion::StaleOrExpired;
        };
        self.pending = None;
        if now < self.last_now
            || expires_at <= now
            || !matches!(self.readiness(), Readiness::Ready(_))
        {
            return Completion::StaleOrExpired;
        }
        let (session_id, permission, lease_expiry) = match p.attempt.intent {
            Intent::SignIn => {
                if !granted.identity {
                    return Completion::PermissionDenied;
                }
                // Authentication never implicitly grants access to YouTube data.
                (
                    id,
                    Granted {
                        identity: true,
                        ..Granted::default()
                    },
                    expires_at,
                )
            }
            intent => {
                let Some(previous) = self.session else {
                    return Completion::StaleOrExpired;
                };
                let mut permission = Granted {
                    identity: true,
                    youtube_read: previous.permission.youtube_read && granted.youtube_read,
                    youtube_write: previous.permission.youtube_write && granted.youtube_write,
                };
                if !self.requirements.youtube_data_release_approved || !granted.identity {
                    self.clear();
                    return Completion::PermissionDenied;
                }
                match intent {
                    Intent::ReadYouTubeData if granted.youtube_read => {
                        permission.youtube_read = true
                    }
                    Intent::WriteYouTubeData if granted.youtube_write => {
                        permission.youtube_write = true
                    }
                    _ => {
                        // An explicit response can also remove an old grant. Keep
                        // only its still-confirmed scopes even if the new one was denied.
                        self.session = Some(Session {
                            id: previous.id,
                            permission,
                            expires_at: expires_at.min(previous.expires_at),
                        });
                        return Completion::PermissionDenied;
                    }
                }
                // The new credential response cannot extend the existing identity
                // lease or assert a scope the user did not request.
                (previous.id, permission, expires_at.min(previous.expires_at))
            }
        };
        self.session = Some(Session {
            id: session_id,
            permission,
            expires_at: lease_expiry,
        });
        Completion::Connected
    }

    /// UI/preflight hint only. Native adapters must validate the real, account-bound
    /// credential and permissions for each request, independent of this result.
    pub fn granted(&mut self, now: u64) -> Granted {
        self.advance(now);
        self.session.map_or(Granted::default(), |s| s.permission)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ready() -> Requirements {
        Requirements {
            own_registered_client: true,
            authentication_release_approved: true,
            provider_available: true,
            secure_vault_available: true,
            youtube_data_release_approved: true,
        }
    }

    fn profile() -> Granted {
        Granted {
            identity: true,
            ..Granted::default()
        }
    }

    fn signed_in(id: &mut Identity) -> AttemptId {
        let attempt = id.begin(Intent::SignIn, 10, 30).unwrap();
        assert_eq!(
            id.complete(attempt.id, profile(), 11, 100),
            Completion::Connected
        );
        attempt.id
    }

    #[test]
    fn all_official_sign_in_is_opt_in_and_platform_specific() {
        let mut state = Identity::new(Platform::AndroidPhone);
        assert_eq!(state.status(0), Status::Guest);
        assert_eq!(
            state.begin(Intent::SignIn, 0, 10),
            Err(StartError::NotReady(Blocked::MissingOwnedClient))
        );
        assert_eq!(
            Platform::AndroidPhone.flow(),
            Some(Flow::AndroidCredentialManager)
        );
        assert_eq!(Platform::AndroidTv.flow(), Some(Flow::TvDeviceCode));
        assert_eq!(Platform::Windows.flow(), Some(Flow::DesktopBrowserPkce));
        assert_eq!(Platform::Linux.flow(), Some(Flow::DesktopBrowserPkce));
        assert_eq!(
            ready().readiness(Platform::Other),
            Readiness::Blocked(Blocked::UnsupportedPlatform)
        );
    }

    #[test]
    fn every_required_gate_fails_closed() {
        let base = ready();
        for (requirements, reason) in [
            (
                Requirements {
                    own_registered_client: false,
                    ..base
                },
                Blocked::MissingOwnedClient,
            ),
            (
                Requirements {
                    authentication_release_approved: false,
                    ..base
                },
                Blocked::AuthenticationReviewRequired,
            ),
            (
                Requirements {
                    provider_available: false,
                    ..base
                },
                Blocked::ProviderUnavailable,
            ),
            (
                Requirements {
                    secure_vault_available: false,
                    ..base
                },
                Blocked::SecureVaultUnavailable,
            ),
        ] {
            let mut state = Identity::new(Platform::Linux);
            state.update_requirements(requirements);
            assert_eq!(
                state.begin(Intent::SignIn, 10, 20),
                Err(StartError::NotReady(reason))
            );
            assert_eq!(state.status(10), Status::Guest);
        }
    }

    #[test]
    fn identity_login_does_not_grant_youtube_permissions() {
        let mut state = Identity::new(Platform::Windows);
        state.update_requirements(ready());
        let attempt = state.begin(Intent::SignIn, 0, 10).unwrap();
        assert_eq!(
            state.complete(
                attempt.id,
                Granted {
                    identity: true,
                    youtube_read: true,
                    youtube_write: true
                },
                1,
                30
            ),
            Completion::Connected
        );
        assert_eq!(state.granted(2), profile());
    }

    #[test]
    fn youtube_authorization_requires_release_review_and_separate_intent() {
        let mut state = Identity::new(Platform::AndroidTv);
        state.update_requirements(Requirements {
            youtube_data_release_approved: false,
            ..ready()
        });
        signed_in(&mut state);
        assert_eq!(
            state.begin(Intent::ReadYouTubeData, 12, 20),
            Err(StartError::AuthorizationReviewRequired)
        );
        assert_eq!(state.granted(13), profile());

        state.update_requirements(ready());
        assert_eq!(
            state.begin(Intent::ReadYouTubeData, 13, 20),
            Err(StartError::SignInRequired)
        );
    }

    #[test]
    fn incremental_scopes_are_minimal_and_expiry_cannot_be_extended() {
        let mut state = Identity::new(Platform::Linux);
        state.update_requirements(ready());
        signed_in(&mut state);
        let read = state.begin(Intent::ReadYouTubeData, 12, 30).unwrap();
        let all = Granted {
            identity: true,
            youtube_read: true,
            youtube_write: true,
        };
        assert_eq!(
            state.complete(read.id, all, 15, 1000),
            Completion::Connected
        );
        assert_eq!(
            state.granted(16),
            Granted {
                identity: true,
                youtube_read: true,
                youtube_write: false
            }
        );
        assert_eq!(state.status(100), Status::Guest);
        assert_eq!(state.granted(100), Granted::default());
    }

    #[test]
    fn incremental_authorization_does_not_retain_unreported_scopes_or_lose_session_id() {
        let mut state = Identity::new(Platform::Linux);
        state.update_requirements(ready());
        let session = signed_in(&mut state);
        let read = state.begin(Intent::ReadYouTubeData, 12, 30).unwrap();
        assert_eq!(
            state.complete(
                read.id,
                Granted {
                    identity: true,
                    youtube_read: true,
                    youtube_write: false
                },
                13,
                90
            ),
            Completion::Connected
        );
        let write = state.begin(Intent::WriteYouTubeData, 14, 30).unwrap();
        assert_eq!(
            state.complete(
                write.id,
                Granted {
                    identity: true,
                    youtube_read: false,
                    youtube_write: true
                },
                15,
                95
            ),
            Completion::Connected
        );
        assert_eq!(
            state.granted(16),
            Granted {
                identity: true,
                youtube_read: false,
                youtube_write: true
            }
        );
        assert!(state.revoke(session));
        assert_eq!(state.status(17), Status::Guest);
    }

    #[test]
    fn declined_or_cancelled_incremental_scope_preserves_live_profile() {
        let mut state = Identity::new(Platform::Linux);
        state.update_requirements(ready());
        signed_in(&mut state);
        let attempt = state.begin(Intent::WriteYouTubeData, 12, 30).unwrap();
        assert_eq!(
            state.complete(attempt.id, profile(), 13, 100),
            Completion::PermissionDenied
        );
        let again = state.begin(Intent::WriteYouTubeData, 14, 30).unwrap();
        assert!(state.cancel(again.id));
        assert_eq!(
            state.complete(again.id, profile(), 15, 100),
            Completion::StaleOrExpired
        );
        assert_eq!(state.granted(16), profile());
    }

    #[test]
    fn denied_incremental_response_clears_revoked_permissions() {
        let mut state = Identity::new(Platform::Linux);
        state.update_requirements(ready());
        signed_in(&mut state);
        let read = state.begin(Intent::ReadYouTubeData, 12, 30).unwrap();
        let granted = Granted {
            identity: true,
            youtube_read: true,
            youtube_write: false,
        };
        assert_eq!(
            state.complete(read.id, granted, 13, 90),
            Completion::Connected
        );
        let write = state.begin(Intent::WriteYouTubeData, 14, 30).unwrap();
        assert_eq!(
            state.complete(write.id, profile(), 15, 90),
            Completion::PermissionDenied
        );
        assert_eq!(state.granted(16), profile());
        let read = state.begin(Intent::ReadYouTubeData, 17, 30).unwrap();
        assert_eq!(
            state.complete(read.id, Granted::default(), 18, 90),
            Completion::PermissionDenied
        );
        assert_eq!(state.status(19), Status::Guest);
    }

    #[test]
    fn delayed_callbacks_cannot_replace_a_new_signin_or_revive_private_session() {
        let mut state = Identity::new(Platform::Windows);
        state.update_requirements(ready());
        let first = state.begin(Intent::SignIn, 0, 10).unwrap();
        let second = state.begin(Intent::SignIn, 1, 10).unwrap();
        assert_eq!(
            state.complete(first.id, profile(), 2, 30),
            Completion::StaleOrExpired
        );
        assert_eq!(state.status(3), Status::Authorizing(Intent::SignIn));
        state.set_private(true);
        assert_eq!(
            state.complete(second.id, profile(), 4, 30),
            Completion::StaleOrExpired
        );
        assert_eq!(state.status(5), Status::Private);
        assert_eq!(state.granted(5), Granted::default());
        assert_eq!(
            state.begin(Intent::SignIn, 6, 10),
            Err(StartError::NotReady(Blocked::PrivateMode))
        );
        state.set_private(false);
        assert_eq!(state.status(7), Status::Guest);
    }

    #[test]
    fn expired_pending_attempt_cannot_complete() {
        let mut state = Identity::new(Platform::AndroidPhone);
        state.update_requirements(ready());
        let attempt = state.begin(Intent::SignIn, 0, 10).unwrap();
        assert_eq!(
            state.complete(attempt.id, profile(), 10, 25),
            Completion::StaleOrExpired
        );
        assert_eq!(state.status(11), Status::Guest);
    }

    #[test]
    fn revoked_signout_and_provider_loss_clear_state_without_affecting_guest() {
        let mut state = Identity::new(Platform::Linux);
        state.update_requirements(ready());
        let old = signed_in(&mut state);
        let new = state.begin(Intent::SignIn, 13, 30).unwrap();
        assert_eq!(
            state.complete(new.id, profile(), 14, 100),
            Completion::Connected
        );
        assert!(!state.revoke(old));
        assert!(state.revoke(new.id));
        assert_eq!(state.status(15), Status::Guest);
        let attempt = state.begin(Intent::SignIn, 16, 30).unwrap();
        state.sign_out();
        assert_eq!(
            state.complete(attempt.id, profile(), 17, 100),
            Completion::StaleOrExpired
        );
        let attempt = state.begin(Intent::SignIn, 18, 30).unwrap();
        state.update_requirements(Requirements {
            provider_available: false,
            ..ready()
        });
        assert_eq!(
            state.complete(attempt.id, profile(), 19, 100),
            Completion::StaleOrExpired
        );
        assert_eq!(state.status(20), Status::Guest);
    }

    #[test]
    fn regressed_clock_never_revives_session_or_new_attempt() {
        let mut state = Identity::new(Platform::Windows);
        state.update_requirements(ready());
        signed_in(&mut state);
        assert_eq!(state.status(20), Status::Connected(profile()));
        assert_eq!(state.granted(19), Granted::default());
        assert_eq!(
            state.begin(Intent::SignIn, 19, 30),
            Err(StartError::InvalidDeadline)
        );
        assert_eq!(state.status(21), Status::Guest);
    }
}
