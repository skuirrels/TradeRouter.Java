package io.github.skuirrels.traderouter.locations;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.spatial.KdItem;
import io.github.skuirrels.traderouter.spatial.KdNode;
import io.github.skuirrels.traderouter.spatial.KdTree;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * The freight rail hubs, indexed spatially, as {@link io.github.skuirrels.traderouter.ports.PortDatabase} holds the
 * sea ports and {@link AirportDatabase} the airports. The embedded hubs are the United States' rail TOFC/COFC
 * terminals in the BTS National Transportation Atlas Database.
 */
public final class RailHubDatabase {
    private final List<RailHub> hubs;
    private final Map<String, RailHub> byId;
    private final Map<String, List<RailHub>> byCode;
    private final KdTree<RailHub> kdTree;

    /**
     * Initializes a database over the given hubs. A later hub with the same identifier replaces an earlier one in its
     * place; identifiers and codes are matched case-insensitively.
     */
    public RailHubDatabase(Iterable<RailHub> hubs) {
        Objects.requireNonNull(hubs, "hubs");
        Map<String, RailHub> found = new LinkedHashMap<>();
        for (RailHub hub : hubs) {
            Objects.requireNonNull(hub, "Hubs cannot contain null.");
            if (hub.id().isBlank()) {
                throw new IllegalArgumentException("Rail hub identifiers cannot be whitespace.");
            }
            found.put(normalize(hub.id()), hub);
        }
        byId = Map.copyOf(found);
        this.hubs = List.copyOf(found.values());
        Map<String, List<RailHub>> codes = new LinkedHashMap<>();
        for (RailHub hub : this.hubs) {
            if (hub.code() != null && !hub.code().isBlank()) {
                codes.computeIfAbsent(normalize(hub.code()), key -> new ArrayList<>()).add(hub);
            }
        }
        Map<String, List<RailHub>> frozen = new LinkedHashMap<>();
        codes.forEach((code, served) -> frozen.put(code, List.copyOf(served)));
        byCode = Map.copyOf(frozen);
        // One point per position, holding the first hub there, so hubs that share a position resolve by rule rather
        // than by the tree's layout. Adding 0.0 folds -0.0 into 0.0.
        Map<List<Double>, RailHub> byPosition = new LinkedHashMap<>();
        for (RailHub hub : this.hubs) {
            Coordinate position = hub.coordinate();
            byPosition.putIfAbsent(List.of(position.longitude() + 0.0, position.latitude() + 0.0), hub);
        }
        List<KdItem<RailHub>> treeItems = new ArrayList<>(byPosition.size());
        for (RailHub hub : byPosition.values()) {
            treeItems.add(new KdItem<>(hub.coordinate(), hub));
        }
        kdTree = new KdTree<>(treeItems);
    }

    /** Number of rail hubs. */
    public int count() {
        return hubs.size();
    }

    /** Every rail hub, in the order first given. */
    public List<RailHub> all() {
        return hubs;
    }

    /** Gets a rail hub by its identifier, case-insensitively, or null when there is none. */
    public RailHub getById(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Rail hub identifier cannot be null or whitespace.");
        }
        return byId.get(normalize(id));
    }

    /**
     * Gets the rail hubs serving the city a UN/LOCODE names, case-insensitively, in the order of {@link #all()};
     * empty when none does. A city can have several, as Chicago (USCHI) does.
     */
    public List<RailHub> getByCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Rail hub code cannot be null or whitespace.");
        }
        return byCode.getOrDefault(normalize(code), List.of());
    }

    /**
     * Finds the rail hub nearest to a geographic coordinate, or null when there are none. Of hubs that share a
     * position, the first in {@link #all()} is returned.
     */
    public RailHub findNearestRailHub(Coordinate coordinate) {
        KdNode<RailHub> nearest = kdTree.nearest(coordinate);
        return nearest == null ? null : nearest.value();
    }

    private static String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
