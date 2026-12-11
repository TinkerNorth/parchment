# First draw of an entering shelf

An AndroidX RecyclerView scrolled an 80 px tall viewport over twelve 240 × 80 px horizontal shelves. Each shelf contained twenty 72 px wide text cards. The same vertical LinearLayoutManager, 880 px scroll and 1,200 ms linear animation drove both shelf implementations. On each pre-draw the fixture checked the identity and width of the first card on every newly visible shelf.

The table aggregates four Android 15 instrumentation runs on a 720 × 1280 ARM64 emulator, build `AE3A.240806.043`. Two runs reversed the configuration order. Each configuration started with a fresh hierarchy. A shelf skipped between draws contributed no sample. The initial stationary shelf is excluded. [All 16 observations](android15.csv)

| Horizontal shelf | Entering shelves drawn | Card binds before first draw | Binds while shelf detached | Median measure/layout CPU per entered shelf |
| --- | ---: | ---: | ---: | ---: |
| Parchment, adjacent count 0 | 36 | 157 | 0 | 17.42 ms |
| Parchment, adjacent count 2 | 40 | 178 | 0 | 8.48 ms |
| RecyclerView, initial count 0 | 41 | 164 | 0 | 10.53 ms |
| RecyclerView, initial count 3 | 37 | 148 | 7 | 16.17 ms |

Parchment’s adjacent setting works from movement inside the shelf. Vertical movement of its parent produced zero detached card binds in both configurations. RecyclerView’s nested initial setting admitted seven detached card binds across 37 entering shelves. Every sampled shelf displayed its own first card on its first draw.

The CPU column measures the enclosing shelf’s measure and layout calls since the previous pre-draw. Each trial contributes its total divided by the number of entering shelves drawn. The table reports the median of those four values. Scheduling, skipped shelves, debug instrumentation and emulator load varied across runs. These observations establish when preparation occurred. They provide insufficient evidence for a frame-time ranking or for enabling speculative initial binding by default.

Run the device test in a checkout with an Android SDK and an attached device. Its output uses the `ParchmentShelfEntry` logcat tag. Set the instrumentation argument `reverseShelfOrder=true` to reverse the four configurations.

```sh
./gradlew :library:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=mobi.parchment.widget.adapterview.ShelfEntryInstrumentedTest
```
