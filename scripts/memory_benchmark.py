#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Sample whole-process foreground memory on the release scrolling fixture."""
import argparse
import hashlib
import json
from pathlib import Path
import re
from statistics import median
import subprocess
import time
import uuid

from scroll_benchmark import Device, PACKAGE, TrialError, check_motion, check_trial_failure, trial_error

DISPLAY_DELAY_SECONDS = 0.85


def parse_meminfo(raw):
    processes = re.findall(r'\*\* MEMINFO in pid (\d+) \[([^\]]+)\] \*\*', raw)
    if len(processes) != 1 or processes[0][1] != PACKAGE:
        raise ValueError('Expected one benchmark process in meminfo')
    header = re.search(r'^\s*Pss\(KB\)\s+Rss\(KB\)\s*$', raw, re.MULTILINE)
    if not header:
        raise ValueError('Missing Pss(KB) and Rss(KB) app summary')
    summary = raw[header.end():]
    values = {'pid': int(processes[0][0])}
    for name in ('Java Heap', 'Native Heap'):
        heap = re.search(r'^\s*' + name + r':\s+(\d+)\s+(\d+)\s*$', summary, re.MULTILINE)
        if not heap:
            raise ValueError('Missing heap summary for ' + name)
        key = name.lower().replace(' ', '_')
        # The first heap column holds private resident pages attributed to this category.
        values[key + '_private_kib'], values[key + '_rss_kib'] = map(int, heap.groups())
    total = re.search(r'TOTAL PSS:\s*(\d+)\s+TOTAL RSS:\s*(\d+)\s+'
                      r'TOTAL SWAP (PSS|\(KB\)):\s*(\d+)', summary)
    if not total:
        raise ValueError('Missing process totals')
    values['total_pss_kib'] = int(total[1])
    values['total_rss_kib'] = int(total[2])
    swap_key = 'total_swap_pss_kib' if total[3] == 'PSS' else 'total_swap_kib'
    values[swap_key] = int(total[4])
    return values


def sample(device, scene, engine, trial_id):
    row = {'scene': scene, 'engine': engine, 'trial_id': trial_id}
    try:
        device.run('shell', 'am', 'force-stop', PACKAGE)
        launch = device.run('shell', 'am', 'start', '-W', '-n', PACKAGE + '/.BenchmarkActivity',
                            '--es', 'engine', engine, '--es', 'workload', 'steady', '--es',
                            'token', trial_id, '--ez', 'pattern', str(scene == 'carousel').lower())
        launch_return = time.monotonic()
        time.sleep(DISPLAY_DELAY_SECONDS)
        row['dump_start_after_launch_ms'] = round((time.monotonic() - launch_return) * 1000)
        meminfo = device.run('shell', 'dumpsys', 'meminfo', '--local', '-s', PACKAGE)
        row['dump_end_after_launch_ms'] = round((time.monotonic() - launch_return) * 1000)
        # Failed captures are saved too. Validate each report before adding its raw output.
        row.update(parse_meminfo(meminfo))
        row['meminfo'] = meminfo
        lines = launch.splitlines()
        statuses = [line for line in lines if line.startswith('Status:')]
        states = [line for line in lines if line.startswith('LaunchState:')]
        if statuses != ['Status: ok'] or states != ['LaunchState: COLD']:
            raise TrialError('Expected a cold activity launch')
        row['launch'] = launch
        marker = 'RESULT ' + trial_id + ' '
        deadline = time.monotonic() + 30
        first_log = True
        while time.monotonic() < deadline:
            log = device.run('logcat', '-d', '-v', 'raw', '--pid', str(row['pid']), '-s', 'ParchmentBench')
            lines = log.splitlines()
            for line in lines:
                check_trial_failure(line, trial_id)
            result = next((line for line in lines if line.startswith(marker)), None)
            if result is not None:
                trial = json.loads(result[len(marker):])
                if (trial['scene'], trial['engine'], trial['workload']) != (scene, engine, 'steady'):
                    raise TrialError('Wrong workload reported')
                row['trial'] = trial
                if first_log:
                    raise TrialError('Activity already finished when snapshot was checked')
                failures = check_motion(trial)
                if failures:
                    raise TrialError('Unexpected motion: ' + ', '.join(failures))
                return row
            first_log = False
            time.sleep(.15)
        raise TrialError('Timed out waiting for the captured process to finish its workload')
    except (ValueError, TypeError, KeyError):
        row['error'] = 'Invalid benchmark result or memory report'
        return row
    except (RuntimeError, subprocess.SubprocessError) as failure:
        row['error'] = trial_error(failure)
        return row


def check_pair(rows):
    indexed = {row['engine']: row for row in rows}
    if len(rows) != 2 or set(indexed) != {'parchment', 'recycler'}:
        raise ValueError('Expected one capture from each engine per pair')
    if any('error' in row for row in rows):
        raise ValueError('Pair includes a failed capture')
    for field in ('start_px', 'end_px', 'travel_px', 'updates'):
        if rows[0]['trial'][field] != rows[1]['trial'][field]:
            raise ValueError('Mismatched pair: ' + field)
    return indexed


def aggregate(rows):
    builds = {(row['label'], row['apk_sha256'], row['serial'], row['fingerprint']) for row in rows}
    if len(builds) != 1:
        raise ValueError('Expected results from one APK and device')
    pairs = {}
    for row in rows:
        pairs.setdefault((row['scene'], row['iteration']), []).append(row)
    max_iteration = max(row['iteration'] for row in rows)
    if max_iteration < 0:
        raise ValueError('No measured pairs')
    if set(pairs) != {(s, i) for s in ('list', 'carousel') for i in range(-1, max_iteration + 1)}:
        raise ValueError('Missing or unexpected scene/iteration')
    matched = {key: check_pair(pair) for key, pair in pairs.items()}
    results = {}
    for scene in ('list', 'carousel'):
        measured = [matched[scene, i] for i in range(max_iteration + 1)]
        results[scene] = {}
        for metric in ('total_pss_kib', 'total_rss_kib', 'java_heap_private_kib',
                       'native_heap_private_kib'):
            left = [pair['parchment'][metric] for pair in measured]
            right = [pair['recycler'][metric] for pair in measured]
            deltas = [p - r for p, r in zip(left, right, strict=True)]
            results[scene][metric] = (len(deltas), median(left), median(right), median(deltas),
                                      min(deltas), max(deltas))
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    summary = commands.add_parser('summarize', help='Print per-engine medians and paired differences')
    summary.add_argument('raw', type=Path)
    collect = commands.add_parser('collect', help='Collect foreground memory snapshots')
    collect.add_argument('--serial', required=True)
    collect.add_argument('--apk', required=True, type=Path)
    collect.add_argument('--label', required=True)
    collect.add_argument('--output', required=True, type=Path)
    collect.add_argument('--pairs', type=int, default=6)
    args = parser.parse_args()
    if args.command == 'summarize':
        rows = [json.loads(line) for line in args.raw.read_text(encoding='utf-8').splitlines()]
        print('scene metric pairs parchment_median recycler_median delta_median delta_min delta_max')
        for scene, metrics in aggregate(rows).items():
            for metric, values in metrics.items():
                print(scene, metric, *values)
        return 0
    if args.pairs < 1:
        parser.error('pairs must be positive')
    device = Device(args.serial)
    with args.output.open('x', encoding='utf-8') as output:
        device.run('install', '-r', str(args.apk))
        compilation = device.run('shell', 'cmd', 'package', 'compile', '-f', '-m', 'speed', PACKAGE)
        if compilation != 'Success':
            raise RuntimeError('Precompilation failed')
        metadata = dict(label=args.label, serial=args.serial,
                        apk_sha256=hashlib.sha256(args.apk.read_bytes()).hexdigest(),
                        fingerprint=device.run('shell', 'getprop', 'ro.build.fingerprint'),
                        emulator=device.run('shell', 'getprop', 'ro.kernel.qemu') == '1')
        for scene in ('list', 'carousel'):
            for iteration in range(-1, args.pairs):
                order = ('parchment', 'recycler') if iteration % 2 == 0 else ('recycler', 'parchment')
                pair = []
                for index, engine in enumerate(order):
                    row = sample(device, scene, engine, uuid.uuid4().hex)
                    row.update(metadata, iteration=iteration, order=index)
                    print(scene, iteration, engine, row.get('error', row.get('total_pss_kib')), flush=True)
                    output.write(json.dumps(row, sort_keys=True) + '\n')
                    output.flush()
                    pair.append(row)
                if any('error' in row for row in pair):
                    return 1
                check_pair(pair)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
