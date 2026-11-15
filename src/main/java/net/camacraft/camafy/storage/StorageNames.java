package net.camacraft.camafy.storage;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a namespace and a key may be (0.1.98). Both are lower-cased by Camafy (so every backend agrees, a Windows folder
 * included) and must be safe as a file name: a namespace is dotted words ({@code gamestart.unlocks}, up to 64
 * characters), a key letters, digits, {@code _ - .} (a player's UUID, {@code leaderboard}, up to 128 characters), never
 * starting or ending with a dot and never a name Windows keeps for devices ({@code con}, {@code nul}, {@code com1}).
 *
 * @since 0.1.98
 */
public final class StorageNames {
    public static final int MAX_NAMESPACE = 64;
    public static final int MAX_KEY = 128;

    private static final Pattern NAMESPACE = Pattern.compile("[a-z][a-z0-9_-]*(\\.[a-z0-9_-]+)*");
    private static final Pattern KEY = Pattern.compile("[a-z0-9_-][a-z0-9_.-]*");
    private static final Set<String> DEVICES = Set.of("con", "prn", "aux", "nul",
            "com0", "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt0", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private StorageNames() {}

    /** The namespace as stored (lower case), or null when it can't be one. */
    @Nullable
    public static String namespace(@Nullable String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.isEmpty() || n.length() > MAX_NAMESPACE || !NAMESPACE.matcher(n).matches()) return null;
        return device(n) ? null : n;
    }

    /** The key as stored (lower case), or null when it can't be one. */
    @Nullable
    public static String key(@Nullable String key) {
        if (key == null) return null;
        String k = key.trim().toLowerCase(Locale.ROOT);
        if (k.isEmpty() || k.length() > MAX_KEY || !KEY.matcher(k).matches() || k.endsWith(".") || k.contains("..")) return null;
        return device(k) ? null : k;
    }

    private static boolean device(String name) {
        int dot = name.indexOf('.');
        return DEVICES.contains(dot < 0 ? name : name.substring(0, dot));
    }

    /** Why {@code namespace} can't be one, for a message. */
    static String whyNotNamespace(String namespace) {
        return "'" + namespace + "' isn't a namespace (dotted lower-case words, letters, digits, _ and -, up to " + MAX_NAMESPACE + " characters)";
    }

    /** Why {@code key} can't be one, for a message. */
    static String whyNotKey(String key) {
        return "'" + key + "' isn't a key (letters, digits, _, - and ., up to " + MAX_KEY + " characters, not a device name)";
    }
}
