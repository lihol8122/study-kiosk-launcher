package com.study.kiosklauncher;

/**
 * Pure Java 8 allowlisted parser for remote commands sent via /api/device/sync.
 */
public final class RemoteCommandParser {

    public enum CommandType {
        INVALID,
        EXTEND,
        RESET,
        TOAST,
        HOME,
        LOCATE,
        SETPIN
    }

    public static final class ParsedCommand {
        public final CommandType type;
        public final String packageName;
        public final int minutes;
        public final String message;
        public final String pin;

        public ParsedCommand(CommandType type, String packageName, int minutes, String message, String pin) {
            this.type = type;
            this.packageName = packageName;
            this.minutes = minutes;
            this.message = message;
            this.pin = pin;
        }

        public boolean isValid() {
            return type != CommandType.INVALID;
        }
    }

    private static final ParsedCommand INVALID = new ParsedCommand(CommandType.INVALID, null, 0, null, null);

    private RemoteCommandParser() {
    }

    public static boolean isValidPackageName(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.length() > 255) return false;
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    public static boolean isValidPin(String pin) {
        if (pin == null || pin.length() < 4 || pin.length() > 16) return false;
        for (int i = 0; i < pin.length(); i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    public static ParsedCommand parse(String rawCommand) {
        if (rawCommand == null) return INVALID;
        String cmd = rawCommand.trim();
        if (cmd.isEmpty() || cmd.length() > 200) return INVALID;

        if ("home".equals(cmd)) {
            return new ParsedCommand(CommandType.HOME, null, 0, null, null);
        }
        if ("locate".equals(cmd)) {
            return new ParsedCommand(CommandType.LOCATE, null, 0, null, null);
        }
        if (cmd.startsWith("toast:")) {
            String msg = cmd.substring("toast:".length()).trim();
            if (msg.isEmpty() || msg.length() > 180) return INVALID;
            return new ParsedCommand(CommandType.TOAST, null, 0, msg, null);
        }
        if (cmd.startsWith("reset:")) {
            String pkg = cmd.substring("reset:".length()).trim();
            if (!isValidPackageName(pkg)) return INVALID;
            return new ParsedCommand(CommandType.RESET, pkg, 0, null, null);
        }
        if (cmd.startsWith("extend:")) {
            String[] parts = cmd.split(":");
            if (parts.length != 3) return INVALID;
            String pkg = parts[1].trim();
            if (!isValidPackageName(pkg)) return INVALID;
            int min;
            try {
                min = Integer.parseInt(parts[2].trim());
            } catch (NumberFormatException e) {
                return INVALID;
            }
            if (min < 1 || min > 1440) return INVALID;
            return new ParsedCommand(CommandType.EXTEND, pkg, min, null, null);
        }
        if (cmd.startsWith("setpin:")) {
            String pin = cmd.substring("setpin:".length()).trim();
            if (!isValidPin(pin)) return INVALID;
            return new ParsedCommand(CommandType.SETPIN, null, 0, null, pin);
        }
        return INVALID;
    }
}
