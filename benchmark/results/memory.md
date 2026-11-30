# Foreground process memory on API 35

The 2.4.0 candidate used less total process PSS than RecyclerView in every measured pair. The median difference was 393 KiB on the list and 454.5 KiB on the carousel. Android attributed 52 KiB and 60 KiB more private resident Java heap to the candidate in the same paired comparisons.

Each pair runs the same 384 px steady scroll on Parchment and RecyclerView 1.4.0. The ordinary list shows uniform cards. The circular carousel combines one large and two small cards per page and scrolls across the wrap point. Each release APK contains both engines. The 2.3.0 input comes from `7cd0772` and the 2.4.0 candidate from `1b6e369`. The SHA-256 digest in each row identifies the APK used for its frame and memory runs. [2.3.0 raw snapshots](memory-baseline.jsonl) · [2.4.0 candidate raw snapshots](memory-candidate.jsonl)

The runner installs and precompiles the APK on the same Android 15 ARM64 emulator, force-stops the benchmark package before every launch, and waits for `am start -W` to report a cold foreground launch. It requests one `dumpsys meminfo --local -s` snapshot 850 ms after the launch command returns. Android's system service reads process memory without invoking the benchmark app's memory dump. The runner rejects a sample if the completion token is already in the process log immediately after the snapshot. It then waits for that process and trial token to report successful geometry and the full 384 px of travel. Each scene has one excluded warmup pair and six measured pairs in alternating engine order. The raw rows include launch output, the memory report, the snapshot timing relative to the launch command, and the completed trial. [Android memory diagnostics](https://developer.android.com/tools/dumpsys#meminfo) · [Android 15 memory dump implementation](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android15-release/services/core/java/com/android/server/am/ActivityManagerService.java)

PSS counts private resident pages and a proportional share of shared pages. RSS counts resident pages in full, including shared pages. Android reported zero swap in every snapshot. The tables use KiB (1,024 bytes) for Android's `KB` figures. Each paired difference is Parchment minus RecyclerView for the same scene, APK and iteration. The range gives the smallest and largest of the six paired differences. The two APKs ran in separate sessions, so the pairing applies within each revision.

## Total process memory

| APK | Scene | Metric | Parchment median (KiB) | RecyclerView median (KiB) | Median paired difference (KiB) | Paired range (KiB) |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| 2.3.0 | List | PSS | 19,500 | 20,433 | −953 | −1,050 to −562 |
| 2.3.0 | List | RSS | 137,572 | 138,570 | −978 | −1,172 to −608 |
| 2.3.0 | Carousel | PSS | 19,814 | 20,565.5 | −752.5 | −784 to −602 |
| 2.3.0 | Carousel | RSS | 138,442 | 139,228 | −734 | −860 to −196 |
| 2.4.0 candidate | List | PSS | 20,164.5 | 20,540 | −393 | −462 to −284 |
| 2.4.0 candidate | List | RSS | 138,196 | 138,600 | −426 | −512 to −312 |
| 2.4.0 candidate | Carousel | PSS | 20,097.5 | 20,573.5 | −454.5 | −635 to −341 |
| 2.4.0 candidate | Carousel | RSS | 138,746 | 139,246 | −478 | −656 to −392 |

## Private resident heap categories

Android assigns private dirty Dalvik and private ART mappings to the Java summary category. The native category contains private dirty malloc pages. These figures measure resident pages associated with each heap. [Android memory category definitions](https://developer.android.com/reference/android/os/Debug.MemoryInfo#getMemoryStat(java.lang.String))

| APK | Scene | Metric | Parchment median (KiB) | RecyclerView median (KiB) | Median paired difference (KiB) | Paired range (KiB) |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| 2.3.0 | List | Java | 1,184 | 1,140 | +44 | +40 to +48 |
| 2.3.0 | List | Native | 7,406 | 7,416 | −2 | −24 to +40 |
| 2.3.0 | Carousel | Java | 1,182 | 1,134 | +48 | +44 to +52 |
| 2.3.0 | Carousel | Native | 7,424 | 7,386 | +36 | −4 to +108 |
| 2.4.0 candidate | List | Java | 1,192 | 1,140 | +52 | +40 to +56 |
| 2.4.0 candidate | List | Native | 7,420 | 7,410 | +12 | −12 to +32 |
| 2.4.0 candidate | Carousel | Java | 1,192 | 1,132 | +60 | +52 to +64 |
| 2.4.0 candidate | Carousel | Native | 7,430 | 7,400 | +30 | −36 to +100 |

Each snapshot includes the Android runtime, code, rendering and other process memory. The delay starts when the host receives launch completion, so the engines can be on different animation frames. These measurements describe the process footprint during a short cold-process interaction. Peak or retained widget memory, cumulative allocations, GC counts and long-session behavior require separate measurements. Use the dedicated frame trials for timing comparisons.

```sh
python3 scripts/memory_benchmark.py collect --serial SERIAL --apk /tmp/parchment-benchmark-baseline.apk --label baseline --output memory-baseline.jsonl
python3 scripts/memory_benchmark.py collect --serial SERIAL --apk /tmp/parchment-benchmark-candidate.apk --label candidate --output memory-candidate.jsonl
python3 scripts/memory_benchmark.py summarize memory-baseline.jsonl
python3 scripts/memory_benchmark.py summarize memory-candidate.jsonl
```
