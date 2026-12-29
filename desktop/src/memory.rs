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


/// Limit background network/JSON parsing fan-out on compact Windows/Linux PCs.
/// Normal-memory systems retain their existing maximum for throughput.
pub(crate) fn network_workers(maximum: usize) -> usize {
    let cores = std::thread::available_parallelism().map_or(4, usize::from);
    network_worker_limit(cores, compact(), maximum)
}

fn network_worker_limit(cores: usize, low_memory: bool, maximum: usize) -> usize {
    if maximum == 0 {
        return 0;
    }
    if low_memory {
        (cores / 2).clamp(1, 3).min(maximum)
    } else {
        maximum
    }
}

#[test]
fn network_worker_limit_leaves_compact_pc_capacity() {
    assert_eq!(network_worker_limit(1, true, 8), 1);
    assert_eq!(network_worker_limit(2, true, 8), 1);
    assert_eq!(network_worker_limit(4, true, 8), 2);
    assert_eq!(network_worker_limit(8, true, 11), 3);
    assert_eq!(network_worker_limit(32, true, 2), 2);
    assert_eq!(network_worker_limit(8, false, 11), 11);
    assert_eq!(network_worker_limit(8, true, 0), 0);
}
