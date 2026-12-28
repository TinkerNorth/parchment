# Parchment ADPF companion (`:adpf`)

The optional `:adpf` Android library bridges Parchment's pure-Java `WorkloadHintSink` SPI to Android 16 (API 36+) ADPF `APerformanceHint_notifyWorkloadIncrease` using a tiny pure-C11 JNI library (`libparchment_adpf.so`). The core `mobi.parchment:parchment` artifact remains 100% pure Java with zero native libraries and zero runtime dependencies.

To install the published companion from Maven Central, add `implementation("mobi.parchment:parchment-adpf:3.1.0")` (it brings in the matching core artifact). Consume `:adpf` via `implementation(project(":adpf"))` in a source build, or stage both artifacts to your local Maven repository:

```sh
./gradlew :library:publishToMavenLocal :adpf:publishToMavenLocal
```

The optional artifact ID is `mobi.parchment:parchment-adpf`, published alongside the core artifact at the same version.

## Usage

Create an `AdpfWorkloadHintSink` on the UI thread that drives the Parchment collection, attach it with `setWorkloadHintSink`, and detach and close it when the screen is destroyed:

```java
import mobi.parchment.adpf.AdpfWorkloadHintSink;

// In Activity.onCreate or Fragment.onViewCreated (UI thread):
AdpfWorkloadHintSink workloadHintSink = AdpfWorkloadHintSink.create();
listView.setWorkloadHintSink(workloadHintSink);

// Optional: also include GPU workload burst hints for shader masking,
// multi-plane parallax, or 3D card transforms:
listView.setGpuWorkloadHintsEnabled(true);

// In Activity.onDestroy or Fragment.onDestroyView:
listView.setWorkloadHintSink(null);
workloadHintSink.close();
```

When `AbstractAdapterView.setGpuWorkloadHintsEnabled(true)` is active, scroll
bursts include GPU hints alongside CPU hints, and callers can also emit
explicit GPU-only burst hints via `AbstractAdapterView.notifyGpuWorkloadIncrease(long)`
or directly via `AdpfWorkloadHintSink.notifyGpuWorkloadIncrease(boolean gpu, long durationNanos)`
(which validates `durationNanos >= 0` per the `WorkloadHintSink` contract,
treats `gpu == false` as a no-op, and dispatches `(cpu = false, gpu = true)`
on API 36+; Android 16's `APerformanceHint_notifyWorkloadIncrease` does not
accept a duration parameter, so `durationNanos` is validated only and not
forwarded natively).

## Behavior and packaging

- **API 21–35:** `AdpfWorkloadHintSink.isAvailable()` returns `false` without calling `System.loadLibrary("parchment_adpf")`, and `AdpfWorkloadHintSink.create()` returns a safe inactive no-op instance (`isActive() == false`).
- **API 36+ (Android 16 / Baklava):** Resolves `APerformanceHint_getManager`, `APerformanceHint_createSession`, `APerformanceHint_closeSession`, and `APerformanceHint_notifyWorkloadIncrease` dynamically from `libandroid.so` via `dlopen`/`dlsym`. Creates a single UI-thread session with `initialTargetWorkDurationNanos = 0` so ADPF does not start a competing HWUI work-duration loop, forwards CPU-only burst hints (`cpu = true, gpu = false`) by default on post-idle touch-downs, fast fling starts, and programmatic jumps (or combined CPU+GPU and explicit GPU-only burst hints via `notifyGpuWorkloadIncrease(boolean, long)` when opted in with `AbstractAdapterView.setGpuWorkloadHintsEnabled(true)`), and respects Parchment's 250 ms cooldown, 100 ms post-idle dwell, and severe thermal throttling.
- **Native footprint:** Built as pure C11 (`ANDROID_STL=none`, zero `libc++_shared.so`, linking only `libdl.so` and `libc.so`) across `arm64-v8a`, `x86_64`, `armeabi-v7a`, and `x86` with 16 KB ELF page alignment (`Align 0x4000`) on 64-bit ABIs, `-fstack-protector-strong`, `_FORTIFY_SOURCE=2` on release builds, full RELRO (`-Wl,-z,relro -Wl,-z,now`), non-executable stack (`-Wl,-z,noexecstack`), hidden default visibility exporting only the four JNI bridge symbols, and `-Wl,--build-id=none` for deterministic ELF output.
- **Diagnostics:** Inspect `isActive()`, `getDispatchedHintCount()`, `getAcceptedHintCount()`, `getRateLimitedHintCount()`, `getGpuDispatchedHintCount()`, `getGpuAcceptedHintCount()`, and `getLastResultCode()` to observe CPU and GPU burst hint delivery and HAL status codes.
