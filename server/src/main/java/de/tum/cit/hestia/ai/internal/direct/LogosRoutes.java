package de.tum.cit.hestia.ai.internal.direct;

import de.tum.cit.hestia.ai.Provider;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Which external models go through Logos, from {@code hestia.ai.logos-routes}: comma-separated
 * entries {@code <provider>:<model>=<Logos model id>}, for example
 * {@code openai:gpt-5.5=<id on Logos>}. The left side is the model as ExamLense names it, the right
 * side the id Logos publishes it under. A model without an entry is called directly, if at all.
 */
final class LogosRoutes {

    private LogosRoutes() {}

    static Map<String, String> parse(String value) {
        Map<String, String> routes = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return Map.of();
        }
        for (String entry : value.split(",")) {
            if (entry.isBlank()) {
                continue;
            }
            int eq = entry.indexOf('=');
            int colon = entry.indexOf(':');
            if (eq < 0 || colon < 0 || colon > eq) {
                throw new IllegalArgumentException(
                        "hestia.ai.logos-routes: expected <provider>:<model>=<Logos model id>, got '" + entry.trim() + "'");
            }
            Provider provider = provider(entry.substring(0, colon).trim());
            String model = entry.substring(colon + 1, eq).trim();
            String logosModel = entry.substring(eq + 1).trim();
            if (model.isEmpty() || logosModel.isEmpty()) {
                throw new IllegalArgumentException("hestia.ai.logos-routes: empty model in '" + entry.trim() + "'");
            }
            routes.put(key(provider, model), logosModel);
        }
        return Map.copyOf(routes);
    }

    static String key(Provider provider, String model) {
        return provider.name() + ":" + model;
    }

    static boolean hasProvider(Map<String, String> routes, Provider provider) {
        String prefix = provider.name() + ":";
        return routes.keySet().stream().anyMatch(k -> k.startsWith(prefix));
    }

    private static Provider provider(String name) {
        Provider provider;
        try {
            provider = Provider.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("hestia.ai.logos-routes: unknown provider '" + name + "'");
        }
        if (!provider.external()) {
            throw new IllegalArgumentException("hestia.ai.logos-routes: '" + name + "' is not an external provider");
        }
        return provider;
    }
}
