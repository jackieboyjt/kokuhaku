package com.kokuhaku.game;

import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/** A walk along a list of points at a steady pace, with the corners rounded off. Server and client work it out the same. */
public final class PathWalker {
    private final List<Vec3d> points;
    private final double[] along;

    public PathWalker(List<Vec3d> route) {
        List<Vec3d> smooth = new ArrayList<>(route);
        for (int pass = 0; pass < 2; pass++) smooth = rounded(smooth);
        points = smooth;
        along = new double[points.size()];
        for (int i = 1; i < along.length; i++) along[i] = along[i - 1] + points.get(i).distanceTo(points.get(i - 1));
    }

    /** Cuts every corner, keeping the two ends. */
    private static List<Vec3d> rounded(List<Vec3d> in) {
        if (in.size() < 3) return in;
        List<Vec3d> out = new ArrayList<>();
        out.add(in.get(0));
        for (int i = 0; i + 1 < in.size(); i++) {
            out.add(in.get(i).lerp(in.get(i + 1), 0.25));
            out.add(in.get(i).lerp(in.get(i + 1), 0.75));
        }
        out.add(in.get(in.size() - 1));
        return out;
    }

    /**
     * How far down a ski run you are, for how far through it the clock is: slow off the top, flat out in the
     * middle, easing up into the finish. The same on the server and the client, so you go down together.
     */
    public static double glide(double progress) {
        double t = Math.max(0, Math.min(1, progress));
        return t - 0.42 * Math.sin(2 * Math.PI * t) / (2 * Math.PI);
    }

    /** Paced walking: how far along, 0..1, for how far through the walk's time. Worked out once, on first use. */
    private double[] paced;
    private static final double PACE_STEP = 0.25, SETTING_OFF = 2.5, SLOWEST_CORNER = 0.78, ARRIVING = 2.0, ON_STEPS = 0.7;

    /**
     * How far along a walk you are, for how far through its time: someone walking, not a camera on a rail. You
     * take a step or two to get going, slow a little round a corner, and ease up as you get there; on the straight
     * you make it up. The same on the server and the client, so the people beside you keep step with the camera.
     */
    public double paced(double progress) {
        double t = Math.max(0, Math.min(1, progress));
        if (paced == null) paced = pacing();
        double at = t * (paced.length - 1);
        int i = (int) Math.min(paced.length - 2, Math.floor(at));
        return paced[i] + (paced[i + 1] - paced[i]) * (at - i);
    }

    /** The time it takes to reach each step along, turned round: how far along for each equal step of time. */
    private double[] pacing() {
        double length = length();
        int steps = Math.max(2, (int) Math.ceil(length / PACE_STEP));
        double[] time = new double[steps + 1];
        for (int s = 1; s <= steps; s++) {
            double d = s * length / steps;
            double speed = 1;
            // Getting going, and arriving.
            speed = Math.min(speed, 0.45 + 0.55 * smooth(d / SETTING_OFF));
            speed = Math.min(speed, 0.55 + 0.45 * smooth((length - d) / ARRIVING));
            // Round a corner: how far the way turns over the next couple of blocks.
            double p = d / length, ahead = Math.min(1, p + 2 / length), behind = Math.max(0, p - 2 / length);
            Vec3d h1 = heading(behind), h2 = heading(ahead);
            double turn = Math.acos(Math.max(-1, Math.min(1, h1.dotProduct(h2))));
            speed = Math.min(speed, 1 - (1 - SLOWEST_CORNER) * Math.min(1, turn / (Math.PI / 2)));
            // Up or down steps, a little slower.
            double rise = Math.abs(at(Math.min(1, p + 1 / length)).y - at(Math.max(0, p - 1 / length)).y);
            speed = Math.min(speed, 1 - (1 - ON_STEPS) * Math.min(1, rise / 1.5));
            time[s] = time[s - 1] + (length / steps) / speed;
        }
        double[] out = new double[steps + 1];
        int j = 0;
        for (int k = 0; k <= steps; k++) {
            double want = time[steps] * k / steps;
            while (j < steps - 1 && time[j + 1] < want) j++;
            double span = time[j + 1] - time[j];
            double f = span <= 0 ? 0 : Math.max(0, Math.min(1, (want - time[j]) / span));
            out[k] = (j + f) / steps;
        }
        out[steps] = 1;
        return out;
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    public double length() {
        return along[along.length - 1];
    }

    /** Where you are this far along, 0..1. */
    public Vec3d at(double progress) {
        double target = Math.max(0, Math.min(1, progress)) * length();
        int i = 0;
        while (i < along.length - 2 && along[i + 1] < target) i++;
        double span = along[i + 1] - along[i];
        return points.get(i).lerp(points.get(i + 1), span <= 0 ? 0 : (target - along[i]) / span);
    }

    /** Which way you're heading: flat, and a unit long. */
    /** How much the way ahead drops for each block along: positive going downhill. */
    public double drop(double progress) {
        double step = 5 / Math.max(5, length());
        Vec3d d = at(Math.min(1, progress + step)).subtract(at(progress));
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        return flat < 1e-3 ? 0 : -d.y / flat;
    }

    public Vec3d heading(double progress) {
        double step = 3 / Math.max(3, length());
        Vec3d d = at(Math.min(1, progress + step)).subtract(at(Math.max(0, progress - step * 0.3)));
        Vec3d flat = new Vec3d(d.x, 0, d.z);
        return flat.lengthSquared() < 1e-4 ? new Vec3d(0, 0, 1) : flat.normalize();
    }
}
