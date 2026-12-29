# Kotlin companions with a frozen 3.1.0 client

Run from the repository root with the [upgrade prerequisites](../README.md).
The first command stages the four existing coordinates. The second copies
the verified core to a fresh repository and adds the candidate BOM and
three Kotlin companions.
Use new output directories for each run. Pass `--offline` to both commands
when the Gradle dependencies and Robolectric images are cached.

```sh
python3 -Bu checks/upgrade/check.py --stage-only --output build/upgrade-staged
python3 -Bu checks/upgrade/coexist.py --staged-repo build/upgrade-staged --output build/upgrade-coexist
```

For a complete local 3.2.0 rehearsal repository, skip staging and run
`python3 -Bu checks/upgrade/coexist.py --repo <repository> --version 3.2.0 --output build/upgrade-coexist`.
CI stages the same candidate version privately and checks it against the tag on release runs.
Neither route uploads a publication.

The [runner](../coexist.py) compiles the core client once against the pinned
3.1.0 artifacts. Two independent Android builds receive the same client AAR,
including its activity, Java and Kotlin probes and XML. Each build gets
a private Maven repository containing only its metadata format and the
candidate binaries. One uses POMs with Gradle redirection disabled. The
other uses only Gradle module metadata.

Both builds import the BOM and request the three companions without
versions. Core arrives transitively. The checks require all seven BOM
constraints and compare the selected coordinates and AAR digests on the
debug and release compile and runtime classpaths. The RecyclerView bridge,
ADPF and layout compiler must stay off these classpaths.

The [probe](src/main/java/test/parchment/runner/UpgradeInstrumentation.kt)
reads the frozen activity's list through the coroutines viewport flow,
passes its visible position into native Compose state, configures the Compose
host controller and exercises the original client's restoration and async
checks. Robolectric runs on API 24, 35 and 37. The app requires API 24, so
the regular API 21 and 23 upgrade runs stay independent.

Use a disposable test emulator to run the four APKs from the output
directory. The runner verifies every APK's digest and size before installing
any of them. Each metadata mode produces a debug APK and an R8-minified,
resource-shrunk release APK.

```sh
python3 -B checks/upgrade/coexist.py --bundle build/upgrade-coexist --serial emulator-5554 --api 35
```
