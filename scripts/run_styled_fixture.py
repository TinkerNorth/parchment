#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Use the tracked adb capture with an original reconstructed styled benchmark runner."""
import importlib.util
from pathlib import Path
import runpy
import subprocess
import sys


def main():
    if len(sys.argv) < 2:
        raise SystemExit("Usage: run_styled_fixture.py RECONSTRUCTED_RUNNER [RUNNER_ARGS...]")
    runner = Path(sys.argv[1]).resolve()
    if runner.name not in ("paired_styled_prefetch.py", "prepared_styled.py", "scroll_benchmark.py"):
        raise SystemExit("Expected the reconstructed paired, prepared or heavy styled fixture runner")
    shared = Path(__file__).with_name("scroll_benchmark.py")
    spec = importlib.util.spec_from_file_location("parchment_live_capture", shared)
    live = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(live)
    sys.path.insert(0, str(runner.parent))
    import scroll_benchmark as original

    if Path(original.__file__).resolve() != runner.with_name("scroll_benchmark.py"):
        raise SystemExit("The original styled comparison module must accompany its runner")
    # The old runners write exception messages and adb stderr into their results.
    # Keep their comparison, validation, arm order and retries intact.
    class FixtureDevice(live.Device):
        def trial(self, *args, **kwargs):
            try:
                return super().trial(*args, **kwargs)
            except (RuntimeError, subprocess.SubprocessError) as failure:
                raise live.TrialError(live.trial_error(failure)) from None

    original.Device = FixtureDevice
    sys.argv = [str(runner), *sys.argv[2:]]
    if runner == Path(original.__file__).resolve():
        return original.main()
    runpy.run_path(str(runner), run_name="__main__")


if __name__ == "__main__":
    raise SystemExit(main())
