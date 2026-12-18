package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaParameters;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.TreeSet;

/** A single map stroke. Keep pointer frequency independent of rendering and project history. */
final class JuliaDragRecording {
    static final int MAX_KEYFRAMES = 64;
    private static final int BUFFER = 512;
    private final ArrayList<JuliaParameters> samples = new ArrayList<>();

    void sample(double x, double y) {
        var point = JuliaExplorer.point(x, y);
        if (!samples.isEmpty() && samples.getLast().equals(point)) return;
        samples.add(point);
        if (samples.size() > BUFFER) {
            var reduced = simplify(BUFFER / 2, 0.25);
            samples.clear();
            samples.addAll(reduced);
        }
    }

    List<JuliaParameters> trace() {
        return List.copyOf(samples);
    }

    List<JuliaParameters> finish(int remaining) {
        if (remaining < 2 || samples.size() < 2) return List.of();
        var points = simplify(Math.min(remaining, MAX_KEYFRAMES), 1);
        return points.stream().allMatch(points.getFirst()::equals) ? List.of() : points;
    }

    private record Split(int from, int to, int at, double error) {}

    // Best-first Douglas-Peucker: spend the remaining budget on the largest map-space error.
    private List<JuliaParameters> simplify(int limit, double tolerance) {
        var indices = new TreeSet<Integer>();
        indices.add(0);
        indices.add(samples.size() - 1);
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Split::error).reversed());
        queue.add(split(0, samples.size() - 1));
        while (indices.size() < limit && queue.element().error() > tolerance) {
            var worst = queue.remove();
            indices.add(worst.at());
            queue.add(split(worst.from(), worst.at()));
            queue.add(split(worst.at(), worst.to()));
        }
        return indices.stream().map(samples::get).toList();
    }

    private Split split(int from, int to) {
        double x = JuliaExplorer.mapX(samples.get(from));
        double y = JuliaExplorer.mapY(samples.get(from));
        double dx = JuliaExplorer.mapX(samples.get(to)) - x;
        double dy = JuliaExplorer.mapY(samples.get(to)) - y;
        double lengthSquared = dx * dx + dy * dy;
        double length = Math.sqrt(lengthSquared);
        double furthest = 0;
        int peak = from;
        int at = from;
        double error = 0;
        for (int i = from + 1; i < to; i++) {
            double px = JuliaExplorer.mapX(samples.get(i)) - x;
            double py = JuliaExplorer.mapY(samples.get(i)) - y;
            double t = lengthSquared == 0 ? 0 : Math.clamp((px * dx + py * dy) / lengthSquared, 0, 1);
            // A straight segment also needs monotone progress. Measure the whole retreat,
            // even when each pointer step is tiny. Splitting at the peak exposes the return leg.
            if (t > furthest) {
                furthest = t;
                peak = i;
            }
            double retreat = (furthest - t) * length;
            if (retreat > error) {
                at = peak;
                error = retreat;
            }
            double distance = Math.hypot(px - t * dx, py - t * dy);
            if (distance > error) {
                at = i;
                error = distance;
            }
        }
        return new Split(from, to, at, error);
    }
}
