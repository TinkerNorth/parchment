# SPDX-License-Identifier: Apache-2.0
"""Check saved shell sampler commands and bound one mosaic run on each device clock."""

from dataclasses import dataclass, replace
from datetime import datetime, timedelta
import hashlib
import re

from check_mosaic_launches import fields


SECOND = 1_000_000_000
MILLISECOND = 1_000_000
CENTISECOND = 10_000_000
DRAIN_MS = 160  # MosaicTelemetry.capture
DAY = 86400 * SECOND
NUMBER = re.compile(r"[1-9][0-9]{0,18}")


@dataclass(frozen=True)
class Sample:
    ticks_per_second: int
    m0: int
    b0: int
    r0: int
    r1: int
    b1: int
    m1: int

    def minimum_suspend_ns(self, prior, *, elapsed_floor_ns=0):
        # On a common Linux boot, BOOTTIME includes accumulated suspend. The sampler
        # reads m0 before b0 and b1 before m1, so these differences are only bounds.
        # Any elapsed time observed before m0 already applies at that first read.
        prior = max(prior, elapsed_floor_ns - self.m0)
        if self.b0 - self.m0 < prior:
            raise ValueError("inconsistent BOOTTIME and MONOTONIC suspend bounds")
        return max(prior, self.b1 - self.m1)


@dataclass(frozen=True)
class Window:
    begin: Sample
    end: Sample
    minimum_suspend_ns: int
    post_destroy_limit_ns: int

    @property
    def latest_completion_ns(self):
        return min(self.end.m0, self.post_destroy_limit_ns - 1)

    def check_wait(self, wait_ms):
        # am start -W subtracts two uptimeMillis() readings, each truncated separately.
        # The result precedes the post-destroy snapshot and the end sampler.
        limit_ms = self.latest_completion_ns // MILLISECOND - self.begin.m1 // MILLISECOND
        if len(wait_ms) > 19 or int(wait_ms) > limit_ms:
            raise ValueError("WaitTime exceeds the end sampler or post-destroy uptime bound")

    def drain_fits(self, earliest_post_ns):
        earliest = (earliest_post_ns // MILLISECOND + DRAIN_MS) * MILLISECOND
        return earliest <= self.latest_completion_ns

    def check_process_delay(self, process):
        # The elapsed time from process start must exceed 159 ms even if the
        # Handler truncates almost a whole millisecond at the post.
        post_limit_ms = (process.after.first_cs + 1) * 10
        # Invert the Handler deadline. A post at any ns of the last
        # admissible uptime millisecond can still meet the deadline.
        last_post_ms = self.latest_completion_ns // MILLISECOND - DRAIN_MS
        last_post_ns = (last_post_ms + 1) * MILLISECOND - 1
        required = process.start_ms * MILLISECOND - last_post_ns
        if process.start_ms + DRAIN_MS > post_limit_ms or required > self.end.b0 - self.end.m0:
            raise ValueError("reported process start leaves no time for the telemetry drain")
        # Suspend already needed by the post also applies at the snapshot and later launches.
        return replace(
            self,
            minimum_suspend_ns=max(self.minimum_suspend_ns, required),
            post_destroy_limit_ns=min(self.post_destroy_limit_ns, post_limit_ms * MILLISECOND - required),
        )

    def check(self, run):
        if not self.begin.m1 < run.first_ns <= run.last_ns < self.end.m0:
            raise ValueError("telemetry outside the shell markers' monotonic interval")
        if run.last_ns >= self.post_destroy_limit_ns:
            raise ValueError("telemetry outside the post-destroy uptime bound")
        # The main Handler schedules the drain after the navigation callback.
        # Frames can arrive during that delay, so use the marker alone here.
        if not self.drain_fits(run.navigation_end_ns):
            raise ValueError("telemetry drain exceeds the end sampler or post-destroy uptime bound")


def reply(commands, expected):
    line = next(commands, None)
    if line is None:
        raise ValueError("missing sampler command")
    row = fields(line)
    if row.keys() != {"argv", "returncode", "stdout", "stderr"} or row["argv"] != expected:
        raise ValueError("expected the selected adb sampler command")
    if type(row["returncode"]) is not int or row["returncode"] != 0 or row["stderr"] != "":
        raise ValueError("expected a successful sampler command with empty stderr")
    raw = row["stdout"]
    if not isinstance(raw, str) or not re.fullmatch(r"[^\r\n]+\n", raw):
        raise ValueError("expected one complete LF-terminated sampler record")
    return raw


def verify_install(serial, session, sampler, commands):
    remote = "/data/local/tmp/parchment-clock-" + session
    shell = ["adb", "-s", serial, "shell"]
    if sampler.is_symlink() or not sampler.is_file() or not sampler.stat().st_size:
        raise ValueError("expected the original sampler binary")
    digest = hashlib.sha256(sampler.read_bytes()).hexdigest()
    if reply(commands, shell + ["sha256sum", remote]) != f"{digest}  {remote}\n":
        raise ValueError("installed sampler differs from the supplied binary")
    return (*shell, remote)


def sample(commands, argv, marker):
    raw = reply(commands, [*argv, marker.message])
    parts = raw[:-1].split(" ")
    if len(parts) != 9:
        raise ValueError("expected a label, PID, CLK_TCK and six timestamps")
    label, pid, *values = parts
    if label != marker.message or pid != str(marker.pid) or marker.pid != marker.tid:
        raise ValueError("sampler label or PID differs from the shell marker")
    if not all(NUMBER.fullmatch(value) and int(value) < 2**63 for value in values):
        raise ValueError("invalid sampler tick rate or timestamps")
    result = Sample(*map(int, values))
    if result.m0 > result.m1 or result.b0 > result.b1 or result.r0 > result.r1:
        raise ValueError("sampler clock moved backward")
    return result


def wall_time(event, day):
    # UTC threadtime omits the year. Bind it to the sampler's single capture day.
    midnight = datetime(1970, 1, 1) + timedelta(days=day)
    stamp = event.time
    if (stamp.month, stamp.day) != (midnight.month, midnight.day):
        raise ValueError(f"line {event.number}: expected the sampler's UTC date")
    delta = stamp.replace(year=midnight.year) - datetime(1970, 1, 1)
    return delta // timedelta(milliseconds=1)


def check_elapsed(begin, end, process, fresh, begin_suspend):
    """Check elapsed observations and return their lower bound at the end sampler."""
    pre, post = process.before, process.after
    if not pre.last_cs <= begin.b0 // CENTISECOND <= begin.b1 // CENTISECOND <= post.first_cs:
        raise ValueError("begin marker outside elapsed snapshot bounds")
    if begin.b1 > end.b0 or post.last_cs > end.b0 // CENTISECOND:
        raise ValueError("elapsed observations out of order")
    floor = post.last_cs * CENTISECOND
    if fresh:
        # A tick and a reported millisecond each describe a truncated interval.
        ticks, rate = process.identity.ticks, begin.ticks_per_second
        earliest = begin.m1 + begin_suspend
        if not earliest // MILLISECOND <= process.start_ms <= end.b0 // MILLISECOND:
            raise ValueError("reported start outside the fresh launch's elapsed bounds")
        if ticks < earliest * rate // SECOND or ticks * 1000 >= (process.start_ms + 1) * rate:
            raise ValueError("kernel birth outside the fresh launch's elapsed bounds")
        # A birth tick or start millisecond can fall inside the last uptime bucket.
        birth_ns = (ticks * SECOND + rate - 1) // rate
        floor = max(floor, birth_ns, process.start_ms * MILLISECOND)
    return floor


def check_realtime(begin, end, start_marker, activity, end_marker, process):
    pre, post = process.before, process.after
    day = pre.epoch_ns // DAY
    if not pre.epoch_ns <= begin.r0 <= begin.r1 <= post.epoch_ns <= end.r0 or end.r1 // DAY != day:
        raise ValueError("expected the sampler and process observations in order on one UTC date")
    for marker, reading in ((start_marker, begin), (end_marker, end)):
        if not reading.r0 // MILLISECOND <= wall_time(marker, day) <= reading.r1 // MILLISECOND:
            raise ValueError(f"line {marker.number}: UTC shell timestamp outside realtime sample")
    first = activity.first
    if wall_time(first, day) < begin.r1 // MILLISECOND:
        raise ValueError(f"line {first.number}: {first.tag} precedes the begin observation")
    if not begin.r1 // MILLISECOND <= wall_time(activity.destroy, day) <= post.epoch_ns // MILLISECOND:
        raise ValueError("Activity destroy outside the begin and after observations")


def check_window(previous, commands, argv, start_marker, activity, end_marker, process, fresh):
    begin = sample(commands, argv, start_marker)
    end = sample(commands, argv, end_marker)
    pre = process.before
    prior_suspend = 0
    if previous is not None:
        prior = previous.end
        earliest = prior.m1 + previous.minimum_suspend_ns
        if (prior.m1 > begin.m0 or prior.b1 > begin.b0
                or earliest // CENTISECOND > pre.first_cs
                or prior.r1 > pre.epoch_ns or prior.r1 // DAY != pre.epoch_ns // DAY):
            raise ValueError("clock evidence overlaps the previous launch or changes UTC date")
        prior_suspend = previous.minimum_suspend_ns
    rate = begin.ticks_per_second
    if rate != end.ticks_per_second or (previous is not None and previous.end.ticks_per_second != rate):
        raise ValueError("sampler CLK_TCK changed")
    begin_suspend = begin.minimum_suspend_ns(prior_suspend, elapsed_floor_ns=pre.last_cs * CENTISECOND)
    end_floor = check_elapsed(begin, end, process, fresh, begin_suspend)
    check_realtime(begin, end, start_marker, activity, end_marker, process)
    end_suspend = end.minimum_suspend_ns(begin_suspend, elapsed_floor_ns=end_floor)
    # The first post-destroy uptime is truncated. Suspend observed at the end
    # might have occurred after the last frame. Start with the begin bound.
    post_limit = (process.after.first_cs + 1) * CENTISECOND
    window = Window(begin, end, end_suspend, post_limit - begin_suspend)
    return window.check_process_delay(process)
