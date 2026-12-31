package com.study.kiosklauncher;

import java.util.Locale;
import java.util.Random;

/**
 * Property-Based Tests for app/ pure Java 8 domain modules (PBT-01 ~ PBT-08).
 */
public class AppDomainPbtTest {

    private static String randomDigits(Random rng, int minLen, int maxLen) {
        int len = minLen + rng.nextInt(maxLen - minLen + 1);
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append((char) ('0' + rng.nextInt(10)));
        }
        return sb.toString();
    }

    private static String randomPkg(Random rng) {
        int segments = 2 + rng.nextInt(3);
        StringBuilder sb = new StringBuilder();
        for (int s = 0; s < segments; s++) {
            if (s > 0) sb.append('.');
            int len = 2 + rng.nextInt(6);
            for (int i = 0; i < len; i++) {
                sb.append((char) ('a' + rng.nextInt(26)));
            }
        }
        return sb.toString();
    }

    private static String formatMinute(int m) {
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    public static void main(String[] args) {
        System.out.println("=== AppDomainPbtTest ===");

        // PBT-02 / PBT-03: PinHasher round-trip & legacy migration (20 runs due to 100k PBKDF2 cost)
        SimplePbt.forAll("PinHasher PBKDF2 verify & legacy upgrade", 20,
                new SimplePbt.Generator<String>() {
                    @Override public String next(Random rng) { return randomDigits(rng, 4, 12); }
                },
                new SimplePbt.Shrinker<String>() {
                    @Override public String shrink(String v) { return v.length() > 4 ? v.substring(0, v.length() - 1) : null; }
                },
                new SimplePbt.Property<String>() {
                    @Override public boolean holds(String pin) {
                        String hashed = PinHasher.hashPin(pin);
                        PinHasher.VerifyResult ok = PinHasher.verifyPin(pin, hashed);
                        PinHasher.VerifyResult wrong = PinHasher.verifyPin(pin + "0", hashed);
                        PinHasher.VerifyResult legacy = PinHasher.verifyPin(pin, PinHasher.legacySha256(pin));
                        return ok.valid && !ok.needsUpgrade && !wrong.valid && legacy.valid && legacy.needsUpgrade;
                    }
                });

        // PBT-03: TimePolicyCalculator effective launch bounds (100 runs)
        SimplePbt.forAll("TimePolicyCalculator effectiveLaunchMs bounds", 100,
                new SimplePbt.Generator<long[]>() {
                    @Override public long[] next(Random rng) {
                        return new long[]{ rng.nextInt(1500), rng.nextInt(1500), rng.nextInt(2000) * 60_000L };
                    }
                },
                null,
                new SimplePbt.Property<long[]>() {
                    @Override public boolean holds(long[] v) {
                        int s = (int) v[0];
                        int d = (int) v[1];
                        long rem = v[2];
                        long eff = TimePolicyCalculator.computeEffectiveLaunchMs(s, d, rem);
                        if (eff < 0L) return false;
                        if (s > 0 && eff > Math.min(s, 1440) * 60_000L) return false;
                        if (d > 0 && eff > Math.max(0L, rem)) return false;
                        return true;
                    }
                });

        // PBT-03: Bedtime complement invariant for start != end (100 runs)
        SimplePbt.forAll("TimePolicyCalculator bedtime complement invariant", 100,
                new SimplePbt.Generator<int[]>() {
                    @Override public int[] next(Random rng) {
                        int s = rng.nextInt(1440);
                        int e = (s + 1 + rng.nextInt(1439)) % 1440;
                        int now = rng.nextInt(1440);
                        return new int[]{ s, e, now };
                    }
                },
                null,
                new SimplePbt.Property<int[]>() {
                    @Override public boolean holds(int[] v) {
                        String s = formatMinute(v[0]);
                        String e = formatMinute(v[1]);
                        boolean inForward = TimePolicyCalculator.isInBedtimeWindow(true, s, e, v[2]);
                        boolean inReverse = TimePolicyCalculator.isInBedtimeWindow(true, e, s, v[2]);
                        return inForward != inReverse;
                    }
                });

        // PBT-03: Sync backoff monotonicity & bounds (100 runs)
        SimplePbt.forAll("TimePolicyCalculator sync backoff monotonic & bounded", 100,
                new SimplePbt.Generator<Integer>() {
                    @Override public Integer next(Random rng) { return rng.nextInt(50); }
                },
                new SimplePbt.Shrinker<Integer>() {
                    @Override public Integer shrink(Integer v) { return v > 0 ? v / 2 : null; }
                },
                new SimplePbt.Property<Integer>() {
                    @Override public boolean holds(Integer n) {
                        long a = TimePolicyCalculator.computeSyncBackoffMs(n);
                        long b = TimePolicyCalculator.computeSyncBackoffMs(n + 1);
                        return a >= 20_000L && b <= 300_000L && a <= b;
                    }
                });

        // PBT-02: RemoteCommandParser extend round-trip (100 runs)
        SimplePbt.forAll("RemoteCommandParser extend round-trip", 100,
                new SimplePbt.Generator<String>() {
                    @Override public String next(Random rng) {
                        return "extend:" + randomPkg(rng) + ":" + (1 + rng.nextInt(1440));
                    }
                },
                null,
                new SimplePbt.Property<String>() {
                    @Override public boolean holds(String cmd) {
                        RemoteCommandParser.ParsedCommand p = RemoteCommandParser.parse(cmd);
                        if (!p.isValid() || p.type != RemoteCommandParser.CommandType.EXTEND) return false;
                        return cmd.equals("extend:" + p.packageName + ":" + p.minutes);
                    }
                });

        System.out.println("AppDomainPbtTest PASSED");
    }
}
