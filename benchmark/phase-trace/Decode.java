// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.InflaterInputStream;
import perfetto.protos.PerfettoTrace.Trace;
import perfetto.protos.PerfettoTrace.TracePacket;

/** Extracts only benchmark buffer tokens, actual display frame starts and corresponding end events. */
public final class Decode {
    private final Map<String, Integer> mLayers = new HashMap<>();

    private int layerId(final String name) {
        final Integer previous = mLayers.get(name);
        if (previous != null) return previous;
        final int next = mLayers.size() + 1;
        mLayers.put(name, next);
        return next;
    }

    private void read(final InputStream source) throws IOException {
        for (final TracePacket packet : Trace.parseFrom(source).getPacketList()) {
            if (packet.hasCompressedPackets()) {
                try (final var inflated =
                        new InflaterInputStream(packet.getCompressedPackets().newInput())) {
                    read(inflated);
                }
            }
            if (!packet.hasFrameTimelineEvent()) continue;
            final var event = packet.getFrameTimelineEvent();
            final long timestamp = packet.getTimestamp();
            final int sequence = packet.getTrustedPacketSequenceId();
            if (event.hasActualSurfaceFrameStart()) {
                final var frame = event.getActualSurfaceFrameStart();
                final String name = frame.getLayerName();
                if (!frame.getIsBuffer()
                        || !name.contains("mobi.parchment.benchmark")
                        || !name.contains("BenchmarkActivity")
                        || name.contains("Splash")
                        || name.contains("Starting Window")) continue;
                final int layer = layerId(name);
                System.out.printf(
                        "a %d %d %d %d %d %d %d%n",
                        sequence, frame.getCookie(), timestamp, layer, frame.getToken(),
                        frame.getDisplayFrameToken(), frame.getPresentType().getNumber());
            } else if (event.hasActualDisplayFrameStart()) {
                final var frame = event.getActualDisplayFrameStart();
                System.out.printf(
                        "d %d %d %d %d %d%n",
                        sequence, frame.getCookie(), timestamp, frame.getToken(),
                        frame.getPresentType().getNumber());
            } else if (event.hasFrameEnd()) {
                System.out.printf(
                        "e %d %d %d%n", sequence, event.getFrameEnd().getCookie(), timestamp);
            }
        }
    }

    public static void main(final String[] args) throws IOException {
        try (final var stream = new FileInputStream(args[0])) {
            new Decode().read(stream);
        }
    }
}
