package com.study.kioskadmin;

import java.util.Random;

/**
 * Example-based unit tests + seed-reproducible PBT tests for AdminInputValidator (PBT-03, PBT-04, PBT-10).
 */
public class AdminInputValidatorTest {

    private static int passed = 0;

    private static void check(String name, boolean cond) {
        if (!cond) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("  [PASS] " + name);
    }

    public static void main(String[] args) {
        System.out.println("=== AdminInputValidatorTest (Unit + PBT) ===");

        // Example-based tests (PBT-10)
        check("Valid device IDs", AdminInputValidator.isValidDeviceId("A1B2")
                && AdminInputValidator.isValidDeviceId("TARGET-A1B2"));
        check("Invalid device IDs", !AdminInputValidator.isValidDeviceId("AB")
                && !AdminInputValidator.isValidDeviceId("BAD/ID"));
        check("Valid pairing code", AdminInputValidator.isValidPairingCode("XYZ123"));
        check("Invalid pairing code", !AdminInputValidator.isValidPairingCode("12"));
        check("Valid HTTPS URL", AdminInputValidator.isValidHttpsUrl("https://study-kiosk.run.app"));
        check("Reject HTTP URL", !AdminInputValidator.isValidHttpsUrl("http://study-kiosk.run.app"));
        check("Normalize strips trailing slashes",
                "https://example.com".equals(AdminInputValidator.normalizeServerUrl("https://example.com///", "https://def.run.app")));
        check("Normalize rejects http",
                AdminInputValidator.normalizeServerUrl("http://evil.com", "https://def.run.app") == null);
        check("Valid HH:MM", AdminInputValidator.isValidHhmm("23:00") && AdminInputValidator.isValidHhmm("07:05"));
        check("Invalid HH:MM", !AdminInputValidator.isValidHhmm("25:00") && !AdminInputValidator.isValidHhmm("12:60"));
        check("Valid PIN", AdminInputValidator.isValidPin("2580") && !AdminInputValidator.isValidPin("123")
                && !AdminInputValidator.isValidPin("abcd"));

        // PBT (100 runs with deterministic seed support)
        long seed = System.getenv("PBT_SEED") != null ? Long.parseLong(System.getenv("PBT_SEED").trim()) : System.nanoTime();
        Random rng = new Random(seed);
        String defUrl = "https://default.run.app";

        for (int i = 0; i < 100; i++) {
            String host = "svc" + rng.nextInt(9999) + ".run.app";
            String slashes = rng.nextBoolean() ? "///" : "";
            String httpsUrl = "https://" + host + slashes;
            String once = AdminInputValidator.normalizeServerUrl(httpsUrl, defUrl);
            String twice = AdminInputValidator.normalizeServerUrl(once, defUrl);
            if (once == null || !once.equals(twice) || once.endsWith("/")) {
                throw new AssertionError("PBT normalizeServerUrl idempotence failed seed=" + seed + " url=" + httpsUrl);
            }
            if (AdminInputValidator.isValidHttpsUrl("http://" + host)) {
                throw new AssertionError("PBT HTTP rejection failed seed=" + seed + " host=" + host);
            }
        }
        System.out.println("  [PBT PASS] normalizeServerUrl idempotence & HTTP rejection (100 runs, seed=" + seed + ")");
        System.out.println("AdminInputValidatorTest PASSED (" + passed + " example assertions + 100 PBT runs)");
    }
}
