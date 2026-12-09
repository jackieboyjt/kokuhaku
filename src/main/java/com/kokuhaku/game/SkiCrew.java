package com.kokuhaku.game;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Who goes down the mountain with you, or up it on the chairs, and where each of them is at any moment of it.
 * Worked out the same on the server, which moves them, and on the client, which draws them exactly where the
 * camera has you, so nobody lags a block behind the way they would if they were only sent where they'd got to.
 * <p>
 * Everything's measured from your own line: how far ahead along it someone is, and how far off to one side.
 * Skiers carve their own turns either side of their lane, drift ahead and fall back, and one may come past you,
 * or go over in the snow and be left behind. Riders sit on the chairs, beside you or on the ones ahead.
 */
public final class SkiCrew {
    public static final int SKIER = 0, RIDER = 1;
    /** Their own turns: how wide, and how far apart down the run. */
    private static final double CARVE = 1.5, CARVE_WAVE = 24, DRIFT = 2.2;
    /** Going over: how far they slide, how quickly they stop, and how long till they sit up. */
    private static final double SLIDE = 5, SLIDE_STOP = 60, LIES_FOR = 0.035;

    /**
     * One of them. lane: blocks to your right (negative, left). ahead0 and ahead1: blocks ahead of you before and
     * after they pass you, between passFrom and passTo (0..1 of the scene). phase: where their turns start.
     * fallAt: when they go over, or negative if they don't.
     */
    public record Member(int id, int kind, double lane, double ahead0, double ahead1, double passFrom, double passTo, double phase, double fallAt) {
    }

    private SkiCrew() {
    }

    public static String encode(List<Member> crew) {
        StringBuilder b = new StringBuilder();
        for (Member m : crew) {
            if (!b.isEmpty()) b.append(';');
            b.append(String.format(Locale.ROOT, "%d,%d,%.2f,%.2f,%.2f,%.3f,%.3f,%.2f,%.3f", m.id, m.kind, m.lane, m.ahead0, m.ahead1, m.passFrom, m.passTo, m.phase, m.fallAt));
        }
        return b.toString();
    }

    public static List<Member> decode(String text) {
        List<Member> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        for (String one : text.split(";")) {
            String[] f = one.split(",");
            if (f.length < 9) continue;
            try {
                out.add(new Member(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), Double.parseDouble(f[4]),
                        Double.parseDouble(f[5]), Double.parseDouble(f[6]), Double.parseDouble(f[7]), Double.parseDouble(f[8])));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static double ease(double t) {
        t = MathHelper.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** How far ahead of you they are, in blocks, this far through the scene. */
    static double ahead(Member m, double scene) {
        double pass = m.passTo > m.passFrom ? ease((scene - m.passFrom) / (m.passTo - m.passFrom)) : 0;
        double drift = m.kind == SKIER ? DRIFT * Math.sin(scene * 23 + m.phase) * Math.min(1, scene * 12) : 0;
        return MathHelper.lerp(pass, m.ahead0, m.ahead1) + drift;
    }

    /** Down in the snow: 0 on their skis, 1 just gone over, and how far into lying there. */
    public static double down(Member m, double scene) {
        if (m.fallAt < 0 || scene < m.fallAt) return 0;
        return Math.min(1, (scene - m.fallAt) / LIES_FOR) + 1;
    }

    public static boolean fallen(Member m, double scene) {
        return m.fallAt >= 0 && scene >= m.fallAt;
    }

    /** Where they are along your line, 0..1, given where you are on it (q) and how far through the scene. */
    public static double along(Member m, PathWalker line, double scene, java.util.function.DoubleUnaryOperator where) {
        double length = Math.max(1, line.length());
        if (!fallen(m, scene)) return MathHelper.clamp(where.applyAsDouble(scene) + ahead(m, scene) / length, 0, 1);
        double at = where.applyAsDouble(m.fallAt) + ahead(m, m.fallAt) / length;
        double slid = SLIDE * (1 - Math.exp(-(scene - m.fallAt) * SLIDE_STOP));
        return MathHelper.clamp(at + slid / length, 0, 1);
    }

    /** How far off to your right, for a place this far down the run in blocks. */
    public static double lateral(Member m, double blocksDown, double scene) {
        if (m.kind == RIDER) return m.lane;
        double carve = CARVE * Math.sin(blocksDown / CARVE_WAVE * Math.PI * 2 + m.phase) * Math.min(1, blocksDown / 20);
        if (fallen(m, scene)) carve = CARVE * Math.sin((blocksDown) / CARVE_WAVE * Math.PI * 2 + m.phase);
        return m.lane + carve;
    }

    /** Where their feet are, flat (y from the line, for the caller to put on the snow), and which way they face. */
    public static Vec3d flat(Member m, PathWalker line, double scene, java.util.function.DoubleUnaryOperator where) {
        double q = along(m, line, scene, where);
        Vec3d at = line.at(q), heading = line.heading(q);
        double side = lateral(m, q * line.length(), scene);
        return new Vec3d(at.x - heading.z * side, at.y, at.z + heading.x * side);
    }

    /** Which way they're going, in degrees the way entities face. */
    public static float yaw(Member m, PathWalker line, double scene, java.util.function.DoubleUnaryOperator where) {
        double q = along(m, line, scene, where);
        double length = Math.max(1, line.length()), step = 1.5 / length;
        Vec3d a = flat(m, line, Math.max(0, scene - 0.002), where), b = flat(m, line, scene, where);
        Vec3d d = b.subtract(a);
        if (d.horizontalLengthSquared() < 1e-6 || fallen(m, scene)) {
            Vec3d h = line.heading(Math.min(1, q + step));
            return (float) (Math.toDegrees(Math.atan2(h.z, h.x)) - 90);
        }
        return (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90);
    }

    /** How hard they're leaning into the turn, in degrees: positive leans to their right. */
    public static float lean(Member m, PathWalker line, double scene, java.util.function.DoubleUnaryOperator where) {
        if (m.kind != SKIER || fallen(m, scene)) return 0f;
        float now = yaw(m, line, scene, where), before = yaw(m, line, Math.max(0, scene - 0.004), where);
        return (float) MathHelper.clamp(MathHelper.wrapDegrees(now - before) * 1.6, -24, 24);
    }
}
