package io.github.skuirrels.traderouter.locations;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.spatial.KdItem;
import io.github.skuirrels.traderouter.spatial.KdNode;
import io.github.skuirrels.traderouter.spatial.KdTree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * The UN/LOCODEs with the airport function and a coordinate, indexed spatially, as
 * {@link io.github.skuirrels.traderouter.ports.PortDatabase} holds the sea ports. UNECE gives the airport function to
 * some city codes that share their IATA code with the airport, such as Rotterdam (NLRTM), so those cities are
 * airports here too, placed at the city.
 */
public final class AirportDatabase {
    private final List<UnLocode> airports;
    private final Map<String, UnLocode> byCode;
    private final KdTree<UnLocode> kdTree;

    /**
     * Initializes a database over the given entries, keeping those with the airport function and a coordinate. Later
     * duplicates replace earlier ones; codes are matched case-insensitively.
     */
    public AirportDatabase(Iterable<UnLocode> entries) {
        Objects.requireNonNull(entries, "entries");
        Map<String, UnLocode> found = new HashMap<>();
        for (UnLocode entry : entries) {
            Objects.requireNonNull(entry, "Entries cannot contain null.");
            String code = normalize(entry.code());
            if (entry.isAirport() && entry.hasCoordinate()) {
                found.put(code, entry);
            } else {
                found.remove(code);
            }
        }
        byCode = Map.copyOf(found);
        airports = found.values().stream()
                .sorted(Comparator.comparing(entry -> normalize(entry.code())))
                .toList();
        // One point per position, holding the lowest code there, so airports that share a position resolve by
        // rule rather than by the tree's layout. Adding 0.0 folds -0.0 into 0.0.
        Map<List<Double>, UnLocode> byPosition = new LinkedHashMap<>();
        for (UnLocode airport : airports) {
            Coordinate position = airport.coordinate();
            byPosition.putIfAbsent(List.of(position.longitude() + 0.0, position.latitude() + 0.0), airport);
        }
        List<KdItem<UnLocode>> treeItems = new ArrayList<>(byPosition.size());
        for (UnLocode airport : byPosition.values()) {
            treeItems.add(new KdItem<>(airport.coordinate(), airport));
        }
        kdTree = new KdTree<>(treeItems);
    }

    /** Builds the airport database from a UN/LOCODE list. */
    public static AirportDatabase fromUnLocodes(UnLocodeDatabase unLocodes) {
        Objects.requireNonNull(unLocodes, "unLocodes");
        return new AirportDatabase(unLocodes.entries());
    }

    /** Number of airports. */
    public int count() {
        return airports.size();
    }

    /** Every airport, ordered by code. */
    public List<UnLocode> all() {
        return airports;
    }

    /** Gets an airport by its UN/LOCODE, case-insensitively, or null when the code is not an airport. */
    public UnLocode getByCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Airport code cannot be null or whitespace.");
        }
        return byCode.get(normalize(code));
    }

    /**
     * Finds the airport nearest to a geographic coordinate, or null when there are none. Of airports that share a
     * position, the one with the lowest code is returned.
     */
    public UnLocode findNearestAirport(Coordinate coordinate) {
        KdNode<UnLocode> nearest = kdTree.nearest(coordinate);
        return nearest == null ? null : nearest.value();
    }

    private static String normalize(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
