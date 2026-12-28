//! Size caches once, before the first batch of thumbnails is decoded.
use std::sync::OnceLock;

pub(crate) fn compact() -> bool {
    static COMPACT: OnceLock<bool> = OnceLock::new();
    *COMPACT.get_or_init(|| limited(physical_kib()))
}

fn limited(kib: Option<u64>) -> bool {
    matches!(kib, Some(1..=8_388_608))
}

#[cfg(target_os = "linux")]
fn physical_kib() -> Option<u64> {
    let info = std::fs::read_to_string("/proc/meminfo").ok()?;
    info.lines().find_map(|line| line.strip_prefix("MemTotal:"))?
        .split_whitespace().next()?.parse().ok()
}

#[cfg(windows)]
fn physical_kib() -> Option<u64> {
    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn GetPhysicallyInstalledSystemMemory(kib: *mut u64) -> i32;
    }
    let mut kib = 0;
    // SAFETY: Windows writes one ULONGLONG to the supplied live output variable.
    (unsafe { GetPhysicallyInstalledSystemMemory(&mut kib) } != 0).then_some(kib)
}

#[cfg(not(any(target_os = "linux", windows)))]
fn physical_kib() -> Option<u64> { None }

#[test]
fn memory_tier_includes_eight_gib_and_tolerates_missing_data() {
    assert!(limited(Some(8 * 1024 * 1024)));
    assert!(limited(Some(4 * 1024 * 1024)));
    assert!(!limited(Some(16 * 1024 * 1024)));
    assert!(!limited(Some(0)));
    assert!(!limited(None));
}
