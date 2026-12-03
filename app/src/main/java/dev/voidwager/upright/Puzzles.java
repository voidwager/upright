package dev.voidwager.upright;

import java.util.Random;

/**
 * Wake-up puzzles, pitched at someone who can do easy mental maths in their sleep.
 * Tier 0 = Medium, 1 = Hard, 2 = Brutal, 3 = past Brutal (snoozes and missed awake checks push you here).
 */
final class Puzzles {
    static final int MATH = 0, SEQ = 1, GRID = 2;

    static final class P {
        int kind;
        String prompt = "", hint = "";
        long answer;
        // memory grid
        int n, litCount, showMs;
        boolean[] lit;
    }

    private Puzzles() {}

    /** A puzzle of a different kind from the last one; {@code force} >= 0 pins the kind (debug builds only). */
    static P make(Random r, int tier, int lastKind, int force) {
        int t = Math.max(0, Math.min(tier, 3));
        int kind = force >= 0 ? force : r.nextInt(3);
        if (force < 0 && kind == lastKind) kind = (kind + 1 + r.nextInt(2)) % 3;
        switch (kind) {
            case MATH: return math(r, t);
            case SEQ: return seq(r, t);
            default: return grid(r, t);
        }
    }

    static int between(Random r, int lo, int hi) { return lo + r.nextInt(hi - lo + 1); }

    /** A number that's no fun to multiply: no round tens, no 11s, no quarters, nothing just past a hundred. */
    static int awkward(Random r, int lo, int hi) {
        while (true) {
            int v = between(r, lo, hi);
            if (v % 10 == 0 || v % 25 == 0) continue;
            if (v < 100 && v % 11 == 0) continue;
            if (v > 100 && v % 100 < 12) continue;
            return v;
        }
    }

    private static P math(Random r, int t) {
        P p = new P();
        p.kind = MATH;
        p.hint = "Work it out";
        long a, b, c, d;
        switch (t) {
            case 0:
                a = awkward(r, 13, 99);
                b = awkward(r, 13, 99);
                p.prompt = a + " × " + b;
                p.answer = a * b;
                break;
            case 1:
                if (r.nextBoolean()) {
                    a = awkward(r, 112, 999);
                    b = awkward(r, 13, 99);
                    p.prompt = a + " × " + b;
                    p.answer = a * b;
                } else {
                    a = awkward(r, 23, 99);
                    b = awkward(r, 23, 99);
                    c = awkward(r, 112, (int) Math.min(999, a * b - 1));
                    p.prompt = a + " × " + b + " − " + c;
                    p.answer = a * b - c;
                }
                break;
            case 2:
                a = awkward(r, 112, 999);
                b = awkward(r, 13, 99);
                c = awkward(r, 13, 99);
                d = awkward(r, 13, 99);
                p.prompt = a + " × " + b + "\n+ " + c + " × " + d;
                p.answer = a * b + c * d;
                break;
            default:
                a = awkward(r, 112, 999);
                b = awkward(r, 112, 999);
                p.prompt = a + " × " + b;
                p.answer = a * b;
        }
        return p;
    }

    private static P seq(Random r, int t) {
        P p = new P();
        p.kind = SEQ;
        p.hint = "What comes next?";
        boolean pick = r.nextBoolean();
        long[] s;
        if (t == 0) s = pick ? doubling(r) : fib(r);
        else if (t == 1) s = pick ? quadratic(r, 2, 4) : alternating(r);
        else s = pick ? interleaved(r) : tribonacci(r);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length - 1; i++) {
            sb.append(s[i]).append(", ");
            if (i == 3 && s.length > 6) sb.append('\n');
        }
        p.prompt = sb.append('?').toString();
        p.answer = s[s.length - 1];
        return p;
    }

    /** x → 2x + d */
    private static long[] doubling(Random r) {
        long[] s = new long[6];
        s[0] = between(r, 2, 9);
        int d = between(r, 1, 5);
        for (int i = 1; i < s.length; i++) s[i] = s[i - 1] * 2 + d;
        return s;
    }

    private static long[] fib(Random r) {
        long[] s = new long[7];
        s[0] = between(r, 2, 12);
        s[1] = between(r, 2, 12);
        for (int i = 2; i < s.length; i++) s[i] = s[i - 1] + s[i - 2];
        return s;
    }

    /** f(n) = a·n² + b·n + c for n = 1..6; always positive and rising. */
    private static long[] quadratic(Random r, int aLo, int aHi) {
        int a = between(r, aLo, aHi), b = between(r, -3, 6), c = between(r, 2, 9);
        long[] s = new long[6];
        for (int n = 1; n <= 6; n++) s[n - 1] = (long) a * n * n + (long) b * n + c;
        return s;
    }

    /** +p, ×q, +p, ×q ... */
    private static long[] alternating(Random r) {
        long[] s = new long[7];
        s[0] = between(r, 2, 9);
        int p = between(r, 2, 7), q = between(r, 2, 3);
        for (int i = 1; i < s.length; i++) s[i] = i % 2 == 1 ? s[i - 1] + p : s[i - 1] * q;
        return s;
    }

    /** Two sequences zipped together: an arithmetic one in the odd places, a geometric one in the even. */
    private static long[] interleaved(Random r) {
        long[] s = new long[8];
        long x = between(r, 2, 9), y = between(r, 2, 5);
        int p = between(r, 3, 9), q = between(r, 2, 3);
        for (int i = 0; i < s.length; i++) {
            if (i % 2 == 0) {
                s[i] = x;
                x += p;
            } else {
                s[i] = y;
                y *= q;
            }
        }
        return s;
    }

    private static long[] tribonacci(Random r) {
        long[] s = new long[8];
        for (int i = 0; i < 3; i++) s[i] = between(r, 1, 6);
        for (int i = 3; i < s.length; i++) s[i] = s[i - 1] + s[i - 2] + s[i - 3];
        return s;
    }

    private static P grid(Random r, int t) {
        P p = new P();
        p.kind = GRID;
        p.n = t < 2 ? 4 : 5;
        p.litCount = new int[]{4, 6, 7, 9}[t];
        p.showMs = new int[]{3000, 2500, 2500, 2000}[t];
        p.lit = new boolean[p.n * p.n];
        int placed = 0;
        while (placed < p.litCount) {
            int i = r.nextInt(p.lit.length);
            if (!p.lit[i]) {
                p.lit[i] = true;
                placed++;
            }
        }
        p.prompt = "Memory grid";
        p.hint = p.litCount + " squares light up for " + (p.showMs / 1000f) + " seconds. Tap them back.";
        return p;
    }
}
