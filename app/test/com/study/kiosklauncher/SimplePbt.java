package com.study.kiosklauncher;

import java.util.Random;

/**
 * Lightweight zero-dependency Property-Based Testing runner for Java 8 (PBT-07, PBT-08, PBT-09).
 * Supports deterministic seed reproducibility (PBT_SEED env var) and automatic shrinking.
 */
public final class SimplePbt {

    public interface Generator<T> {
        T next(Random rng);
    }

    public interface Shrinker<T> {
        T shrink(T value);
    }

    public interface Property<T> {
        boolean holds(T value);
    }

    public static long resolveSeed() {
        String env = System.getenv("PBT_SEED");
        if (env != null && !env.trim().isEmpty()) {
            return Long.parseLong(env.trim());
        }
        return System.nanoTime();
    }

    public static <T> void forAll(String name, int runs, Generator<T> gen, Shrinker<T> shrinker, Property<T> prop) {
        long seed = resolveSeed();
        Random rng = new Random(seed);
        for (int i = 0; i < runs; i++) {
            T candidate = gen.next(rng);
            boolean ok;
            try {
                ok = prop.holds(candidate);
            } catch (Throwable t) {
                ok = false;
            }
            if (!ok) {
                T minimal = candidate;
                if (shrinker != null) {
                    for (int s = 0; s < 32; s++) {
                        T smaller = shrinker.shrink(minimal);
                        if (smaller == null || smaller.equals(minimal)) break;
                        boolean smallerOk;
                        try {
                            smallerOk = prop.holds(smaller);
                        } catch (Throwable t) {
                            smallerOk = false;
                        }
                        if (!smallerOk) {
                            minimal = smaller;
                        } else {
                            break;
                        }
                    }
                }
                throw new AssertionError("PBT FAILED [" + name + "] seed=" + seed
                        + " run=" + i + " minimalCounterexample=" + minimal);
            }
        }
        System.out.println("  [PBT PASS] " + name + " (" + runs + " runs, seed=" + seed + ")");
    }
}
