package com.study.kiosklauncher;

/**
 * Example-based unit tests for app/ pure Java 8 domain modules (PBT-10).
 */
public class AppDomainUnitTest {

    private static int passed = 0;

    private static void check(String name, boolean condition) {
        if (!condition) {
            throw new AssertionError("UNIT TEST FAILED: " + name);
        }
        passed++;
        System.out.println("  [PASS] " + name);
    }

    public static void main(String[] args) {
        System.out.println("=== AppDomainUnitTest ===");

        // 1. PinHasher: PBKDF2 + unique random salts + verification
        String h1 = PinHasher.hashPin("2580");
        String h2 = PinHasher.hashPin("2580");
        check("PBKDF2 prefix format", PinHasher.isPbkdf2Hash(h1) && h1.startsWith("pbkdf2_sha256$100000$"));
        check("Unique salt per hashPin call", !h1.equals(h2));
        PinHasher.VerifyResult ok = PinHasher.verifyPin("2580", h1);
        check("Valid PIN verifies without upgrade", ok.valid && !ok.needsUpgrade);
        check("Wrong PIN rejected", !PinHasher.verifyPin("9999", h1).valid);

        // 2. PinHasher: Legacy unsalted SHA-256 auto-migration
        String legacy = PinHasher.legacySha256("1234");
        PinHasher.VerifyResult mig = PinHasher.verifyPin("1234", legacy);
        check("Legacy SHA-256 verifies and requests upgrade", mig.valid && mig.needsUpgrade);
        check("Legacy SHA-256 rejects wrong PIN", !PinHasher.verifyPin("0000", legacy).valid);

        // 3. TimePolicyCalculator: limits & bedtime & backoff & HTTPS
        check("Effective launch picks min(session, daily)",
                TimePolicyCalculator.computeEffectiveLaunchMs(10, 60, 25 * 60_000L) == 10 * 60_000L);
        check("Effective launch picks remaining daily when smaller",
                TimePolicyCalculator.computeEffectiveLaunchMs(30, 60, 5 * 60_000L) == 5 * 60_000L);
        check("Bedtime wrap-around 23:00..07:00 includes 02:00",
                TimePolicyCalculator.isInBedtimeWindow(true, "23:00", "07:00", 2 * 60));
        check("Bedtime wrap-around 23:00..07:00 excludes 14:00",
                !TimePolicyCalculator.isInBedtimeWindow(true, "23:00", "07:00", 14 * 60));
        check("Sync backoff progression 20s -> 40s -> 80s -> 160s -> 300s cap",
                TimePolicyCalculator.computeSyncBackoffMs(0) == 20_000L
                        && TimePolicyCalculator.computeSyncBackoffMs(1) == 40_000L
                        && TimePolicyCalculator.computeSyncBackoffMs(2) == 80_000L
                        && TimePolicyCalculator.computeSyncBackoffMs(3) == 160_000L
                        && TimePolicyCalculator.computeSyncBackoffMs(4) == 300_000L
                        && TimePolicyCalculator.computeSyncBackoffMs(9) == 300_000L);
        check("HTTPS URL allowlist accepts https and rejects http",
                TimePolicyCalculator.isAllowedServerUrl("https://study-kiosk.run.app")
                        && !TimePolicyCalculator.isAllowedServerUrl("http://study-kiosk.run.app")
                        && !TimePolicyCalculator.isAllowedServerUrl("javascript:alert(1)"));

        // 4. RemoteCommandParser
        RemoteCommandParser.ParsedCommand ext = RemoteCommandParser.parse("extend:com.example.dict:15");
        check("Parse extend command", ext.isValid() && ext.type == RemoteCommandParser.CommandType.EXTEND
                && "com.example.dict".equals(ext.packageName) && ext.minutes == 15);
        check("Reject invalid extend minutes", !RemoteCommandParser.parse("extend:com.example.dict:0").isValid());
        check("Parse setpin valid", RemoteCommandParser.parse("setpin:4321").isValid());
        check("Reject setpin non-numeric", !RemoteCommandParser.parse("setpin:abcd").isValid());
        check("Reject unknown verb", !RemoteCommandParser.parse("shell:ls").isValid());

        System.out.println("AppDomainUnitTest PASSED (" + passed + " assertions)");
    }
}
