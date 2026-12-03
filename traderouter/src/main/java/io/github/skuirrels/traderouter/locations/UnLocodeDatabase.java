package io.github.skuirrels.traderouter.locations;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Lookup over the embedded UN/LOCODE list. Codes are matched case-insensitively.
 */
public final class UnLocodeDatabase {
    private final Map<String, UnLocode> byCode;
    private final int countWithCoordinates;
    private final List<UnLocode> airports;

    /** Initializes a database over the given entries. Later duplicates replace earlier ones. */
    public UnLocodeDatabase(Iterable<UnLocode> entries) {
        Objects.requireNonNull(entries, "entries");
        byCode = new HashMap<>();
        int withCoordinates = 0;
        for (UnLocode entry : entries) {
            byCode.put(normalize(entry.code()), entry);
            if (entry.hasCoordinate()) {
                withCoordinates++;
            }
        }
        countWithCoordinates = withCoordinates;
        airports = byCode.values().stream()
                .filter(entry -> entry.isAirport() && entry.hasCoordinate())
                .sorted(Comparator.comparing(UnLocode::code))
                .toList();
    }

    /** Number of entries. */
    public int count() {
        return byCode.size();
    }

    /** Number of entries that carry coordinates. */
    public int countWithCoordinates() {
        return countWithCoordinates;
    }

    /**
     * Every entry with the airport function and a coordinate, ordered by code, for measuring distances to airports
     * as {@link io.github.skuirrels.traderouter.ports.PortDatabase} does for sea ports. Entries without a coordinate
     * are left out.
     */
    public List<UnLocode> airports() {
        return airports;
    }

    /** Looks up a code, case-insensitively, returning null when absent. */
    public UnLocode getByCode(String code) {
        Objects.requireNonNull(code, "code");
        return byCode.get(normalize(code));
    }

    private static String normalize(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
