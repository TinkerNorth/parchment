# Resolving the Cover Flow allocation peaks

The first host capture of the optimized draw build (`d9de1c23`) failed the
zero-byte maximum for `views.spatial_coverFlow3D_12cards`. The
[original report](initial.json) recorded a peak of 360 bytes in 10,000
operations. The [first of five independent rechecks](recheck.json)
recorded 1,368 bytes. The other four peaked at zero. All six medians
were zero. These reports retained summary statistics only.

A separate Flight Recorder diagnostic with thread-local allocation buffers
disabled showed strings and backing arrays being allocated on the measuring
thread while the VM compiled the hot loop. Their sizes matched the unresolved
fixture labels and harness messages. The diagnostic used different VM
options and supplied no performance measurements for the comparison.

The [harness](../../../allocation/AllocHotPathSuite.java) now prepares the
fixtures before timing and keeps report strings outside the sampling class.
The projection assertion reports the actual bounds on failure. These changes
leave the operations, warmup, trial counts, checksum and zero-byte limits intact.

## Independent process checks

[Raw counts](cover-flow.csv) are in bytes per trial, in execution order within
each process. Each launch ran all fourteen probes with escape analysis off.
Every launch returned frame checksum `361070075372278118`. The table shows
only the Cover Flow probe. Each process warms up for 2,000 operations
once, then measures five trials of 10,000 operations each.

| Harness | JDK | Fresh JVMs | Processes with a nonzero peak |
| --- | --- | ---: | ---: |
| Initial | 25.0.4.1 | 50 | 3 |
| Prepared | 25.0.4.1 | 50 | 0 |
| Prepared | 21.0.7 with `-Xbatch` | 15 | 0 |

The 50 initial launches comprise one batch of 30 and a second batch of 20
interleaved with separate diagnostic experiments. No diagnostic variant
contributes to these counts. The prepared JDK 25 runs use the same options
as the initial runs. The JDK 21 runs exercise the standalone CI configuration.
See the [allocation instructions](../../../allocation/README.md) to repeat a
launch. Each process must pass independently. A clean median cannot override a
failed maximum.
