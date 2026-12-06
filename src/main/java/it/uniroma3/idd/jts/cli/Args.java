package it.uniroma3.idd.jts.cli;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Parser minimale di argomenti nella forma {@code comando --chiave valore --flag}.
 */
final class Args {

    private final String command;
    private final Map<String, String> options = new HashMap<>();
    private final Set<String> flags = new HashSet<>();

    Args(String[] argv) {
        command = argv.length == 0 ? "help" : argv[0];
        for (int i = 1; i < argv.length; i++) {
            String a = argv[i];
            if (!a.startsWith("--")) {
                throw new IllegalArgumentException("Argomento inatteso: " + a);
            }
            String key = a.substring(2);
            if (i + 1 < argv.length && !argv[i + 1].startsWith("--")) {
                options.put(key, argv[++i]);
            } else {
                flags.add(key);
            }
        }
    }

    String command() {
        return command;
    }

    boolean has(String key) {
        return options.containsKey(key) || flags.contains(key);
    }

    boolean flag(String key) {
        return flags.contains(key);
    }

    String get(String key, String def) {
        return options.getOrDefault(key, def);
    }

    String require(String key) {
        String v = options.get(key);
        if (v == null) {
            throw new IllegalArgumentException("Opzione obbligatoria mancante: --" + key);
        }
        return v;
    }

    Path path(String key) {
        return Path.of(require(key));
    }

    int intValue(String key, int def) {
        return options.containsKey(key) ? Integer.parseInt(options.get(key)) : def;
    }

    long longValue(String key, long def) {
        return options.containsKey(key) ? Long.parseLong(options.get(key)) : def;
    }
}
