package io.github.skuirrels.traderouter.movements;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One pickup run: a truck, or other vehicle, collecting at one or more stops and taking the cargo to the hub where
 * main carriage starts. Start a run with {@link #firstCollectionAt(Waypoint)} and add further collections with
 * {@link #collectFrom(Waypoint, TransportMode)}, in the order given; one collection is a direct pickup, several are a
 * milk run. End the run with {@link #to(Waypoint, TransportMode)} and pass runs to
 * {@link MovementPlan#fromPickups(PickupRun...)}. Instances are immutable.
 *
 * <p>.NET starts a run with the static {@code CollectFrom}. Java names the starter differently so that a chained
 * {@code collectFrom} can never resolve to it: Java lets a static method be called through an instance, which would
 * silently start a new run.
 */
public final class PickupRun {
    private final List<RunStop> stops;
    private final RunStop hub;

    private PickupRun(List<RunStop> stops, RunStop hub) {
        this.stops = List.copyOf(stops);
        this.hub = hub;
    }

    List<RunStop> stops() {
        return stops;
    }

    /** The hub the run ends at, with the mode used to reach it, or null before {@link #to} is called. */
    RunStop hub() {
        return hub;
    }

    /**
     * Starts a pickup run with its first collection and no stated cargo.
     *
     * @param origin where the run starts and makes its first collection
     */
    public static PickupRun firstCollectionAt(Waypoint origin) {
        return firstCollectionAt(origin, null, null);
    }

    /**
     * Starts a pickup run with its first collection.
     *
     * @param origin where the run starts and makes its first collection
     * @param kg cargo weight collected here, in kilograms, or null
     * @param teu containers collected here, in TEU, for a full-container pickup, or null
     */
    public static PickupRun firstCollectionAt(Waypoint origin, Double kg, Double teu) {
        Objects.requireNonNull(origin, "origin");
        RunStop.validateCargo(kg, teu);
        // The first stop is not reached by any mode; the value is never read.
        return new PickupRun(List.of(new RunStop(origin, TransportMode.ROAD, kg, teu)), null);
    }

    /**
     * Adds another collection to the run, with no stated cargo, reached from the previous stop by {@code by}.
     *
     * @param stop where the next collection is made
     * @param by mode used from the previous stop to this one
     */
    public PickupRun collectFrom(Waypoint stop, TransportMode by) {
        return collectFrom(stop, by, null, null);
    }

    /**
     * Adds another collection to the run, reached from the previous stop by {@code by}.
     *
     * @param stop where the next collection is made
     * @param by mode used from the previous stop to this one
     * @param kg cargo weight collected here, in kilograms, or null
     * @param teu containers collected here, in TEU, for a full-container pickup, or null
     */
    public PickupRun collectFrom(Waypoint stop, TransportMode by, Double kg, Double teu) {
        RunStop next = RunStop.create(stop, by, kg, teu);
        if (hub != null) {
            throw new IllegalStateException("No collection can be added after the run has gone to the hub.");
        }
        List<RunStop> extended = new ArrayList<>(stops);
        extended.add(next);
        return new PickupRun(extended, null);
    }

    /** Ends the run at the hub where main carriage starts, reached from the last stop by {@code by}. */
    public PickupRun to(Waypoint hub, TransportMode by) {
        Objects.requireNonNull(hub, "hub");
        Objects.requireNonNull(by, "by");
        if (this.hub != null) {
            throw new IllegalStateException("The run already ends at a hub.");
        }
        return new PickupRun(stops, new RunStop(hub, by, null, null));
    }
}
