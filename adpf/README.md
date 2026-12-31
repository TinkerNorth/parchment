# Parchment ADPF companion (`:adpf`)

Use `parchment-adpf` to tell the Android Dynamic Performance Framework (ADPF)
when a Parchment collection is about to start scrolling. The companion owns
the native session. The core library stays pure Java.

## Usage

### CPU hints in the published 3.1.0 release

Add `implementation("mobi.parchment:parchment-adpf:3.1.0")` to the app
module's dependencies. Maven Central supplies the matching core library.
The AAR supports API 21+ and requires `compileSdk` 37 or later.

Create the sink on the UI thread because Android binds the session to the
calling thread. Keep one owner for the lifetime of the collection's view.

```java
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.widget.adapterview.AbstractAdapterView;

final class ScrollHints implements AutoCloseable {
    private final AbstractAdapterView<?, ?> collection;
    private final AdpfWorkloadHintSink sink;

    ScrollHints(AbstractAdapterView<?, ?> collection) {
        this.collection = collection;
        sink = AdpfWorkloadHintSink.create();
        collection.setWorkloadHintSink(sink);
    }

    @Override
    public void close() {
        if (collection.getWorkloadHintSink() == sink) {
            collection.setWorkloadHintSink(null);
        }
        sink.close();
    }
}
```

In a Fragment, store `hints = new ScrollHints(listView)` in `onViewCreated`.
Call `hints.close()` and clear the field in `onDestroyView`. An Activity can
use `onCreate` and `onDestroy`. Closing the sink releases the session. The
identity check leaves a replacement sink attached.

Parchment sends CPU hints for a touch after 100 ms of idle time, a fling
starting at 600 dp/s or faster, and a programmatic jump. The collection must
be attached, visible, enabled, nonempty and active. The host enforces a
250 ms cooldown and suppresses hints under severe thermal load.

## Behavior and packaging

- **API 21–35** — `AdpfWorkloadHintSink.isAvailable()` returns `false` and
  `create()` returns an inactive sink without loading the native library.
- **API 36+ (Android 16)** — The companion resolves
  `APerformanceHint_notifyWorkloadIncrease` dynamically. Check `sink.isActive()`
  to see whether Android opened a session. An inactive sink safely ignores hints.
- **Diagnostics** — Compare `getDispatchedHintCount()`, `getAcceptedHintCount()`
  and `getRateLimitedHintCount()`. Inspect `getLastResultCode()` for the most
  recent native result.
- **Packaging** — The [companion AAR](../docs/COMPATIBILITY_MATRIX.md) includes
  `libparchment_adpf.so` for `arm64-v8a`, `x86_64`, `armeabi-v7a` and `x86`.
  The C11 library uses 16 KB page alignment on 64-bit ABIs and requires no
  `libc++_shared.so`. See the [native build flags](src/main/cpp/CMakeLists.txt)
  and [JNI keep rules](consumer-rules.pro).

## GPU hints in the 3.2.0 source preview

Build both core and the companion from this checkout. In the root build,
use `implementation(project(":adpf"))`. For another app, follow the
[build prerequisites](../CONTRIBUTING.md#getting-set-up) and stage both AARs
under a separate version.

```sh
./gradlew -PVERSION_NAME=3.2.0-local -Dmaven.repo.local="$PWD/build/dev-maven" \
    :library:publishToMavenLocal :adpf:publishToMavenLocal
```

Add the [local repository](../docs/guides/jetpack.md#try-the-preview-in-another-app)
to the app's settings and change the companion version to `3.2.0-local`.
Keep the same `ScrollHints` owner. Call `GpuHints.enable(listView)` once to
include GPU work in scroll hints. Call `GpuHints.beforeTransition(listView)`
only before a separate GPU-heavy operation, such as starting a shader effect.

```java
import mobi.parchment.widget.adapterview.AbstractAdapterView;

final class GpuHints {
    static void enable(AbstractAdapterView<?, ?> collection) {
        collection.setGpuWorkloadHintsEnabled(true);
    }

    static void beforeTransition(AbstractAdapterView<?, ?> collection) {
        collection.notifyGpuWorkloadIncrease(0L);
    }
}
```

The GPU-only call shares the host's [cooldown and thermal checks](../docs/architecture/frames.md#display-and-workload-policy).
Prefer the collection method over calling
`AdpfWorkloadHintSink.notifyGpuWorkloadIncrease(boolean, long)` directly,
which bypasses those checks. The duration must be nonnegative. `0L` means
unspecified. Android 16 has no duration parameter, so the companion validates
the value locally.

Use `getGpuDispatchedHintCount()` and `getGpuAcceptedHintCount()` to track GPU
requests. If the device rejects GPU support, the sink continues with CPU
hints. A `RESULT_PERMISSION_DENIED` result leaves the session open.

## What ran on the device?

[AdpfInstrumentedTest](src/androidTest/java/mobi/parchment/adpf/AdpfInstrumentedTest.java)
checks the fallback paths on API 35. To check whether the device also ran
the native paths, install the ADPF test APK on a dedicated API 36 or later
device and keep the raw class result.

```sh
./gradlew :adpf:assembleDebugAndroidTest
adb -s "$SERIAL" install -t -r adpf/build/outputs/apk/androidTest/debug/adpf-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w -r \
  -e class mobi.parchment.adpf.AdpfInstrumentedTest \
  mobi.parchment.adpf.test/androidx.test.runner.AndroidJUnitRunner
```

Check that all four methods pass. Read the `parchment.adpf.` fields in the
instrumentation result alongside the test count.

- `replacement=same-slot` checks that a closed handle cannot affect the next
  session in its slot. A different slot exercises two sessions but leaves
  slot reuse untested. An unavailable session limits coverage to the path
  reached before creation failed.
- `cpu` and `gpu` report direct calls. `listCpu` and `listGpu` report calls
  from the attached list. A zero dispatch count means that the probe did
  not reach the hardware hint call. Compare dispatch and acceptance counts
  separately. A rejected hint can still satisfy the API contract.

These tests establish which paths ran. Use the [benchmark](../benchmark/README.md)
to compare frame times.
