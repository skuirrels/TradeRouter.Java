package io.github.skuirrels.traderouter.movements;

import io.github.skuirrels.traderouter.common.Coordinate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An immutable, fluent description of a multi-leg movement: one or more pickup runs, main carriage, then one or more
 * delivery runs. Each destination automatically becomes the next leg's origin, so every location code is stated once.
 *
 * <pre>{@code
 * MovementPlan plan = MovementPlan
 *     .fromPickups(
 *         // Run 1: single collection, GBMNC straight to the hub
 *         PickupRun.firstCollectionAt(Waypoint.place("GBMNC"), 450.0, null)
 *             .to(Waypoint.port("GBFXT"), TransportMode.ROAD),
 *
 *         // Run 2: milk run, collects at GBBHM, then GBCVT, then to the hub
 *         PickupRun.firstCollectionAt(Waypoint.place("GBBHM"), 1200.0, null)            // first collection
 *             .collectFrom(Waypoint.place("GBCVT"), TransportMode.ROAD, 830.0, null)    // second collection
 *             .to(Waypoint.port("GBFXT"), TransportMode.ROAD))                          // into the hub
 *
 *     // Main carriage from the hub
 *     .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
 *
 *     .deliverToEach(
 *         // Run 1: single drop, CNSHA straight to CNSZX
 *         DeliveryRun.firstDropAt(Waypoint.place("CNSZX"), TransportMode.ROAD),
 *
 *         // Run 2: multi-drop, CNSHA to CNHGH, then on to CNNGB
 *         DeliveryRun.firstDropAt(Waypoint.place("CNHGH"), TransportMode.ROAD)    // first drop
 *             .dropAt(Waypoint.place("CNNGB"), TransportMode.ROAD));              // second drop
 * }</pre>
 */
public final class MovementPlan {
    private final List<MovementLeg> legs;
    private final Waypoint current;
    private final boolean complete;

    private MovementPlan(Waypoint current, List<MovementLeg> legs, boolean complete) {
        this.current = current;
        this.legs = Collections.unmodifiableList(new ArrayList<>(legs));
        this.complete = complete;
    }

    /** The legs added to the plan so far. */
    public List<MovementLeg> legs() {
        return legs;
    }

    /**
     * Whether the plan has reached delivery, so no pickup or main-carriage leg can follow. A plan whose last call was
     * {@link #deliverTo} can still take further drops with {@code deliverTo}; one ended by
     * {@link #deliverToEach(DeliveryRun...)} takes no more legs.
     */
    public boolean isComplete() {
        return complete || legs.stream().anyMatch(leg -> leg.kind() == LegKind.DELIVERY);
    }

    /** Starts a movement plan at the given waypoint. */
    public static MovementPlan from(Waypoint origin) {
        Objects.requireNonNull(origin, "origin");
        return new MovementPlan(origin, List.of(), false);
    }

    /**
     * Starts a movement plan with one or more pickup runs, one per truck or other vehicle. Every run must end at the
     * same hub, where the next leg, usually main carriage, starts. Runs are named "1", "2" and so on in the order
     * given.
     */
    public static MovementPlan fromPickups(PickupRun... runs) {
        Objects.requireNonNull(runs, "runs");
        if (runs.length == 0) {
            throw new IllegalArgumentException("At least one pickup run is needed.");
        }

        List<MovementLeg> legs = new ArrayList<>();
        Waypoint hub = null;
        for (int r = 0; r < runs.length; r++) {
            PickupRun run = runs[r];
            if (run == null) {
                throw new IllegalArgumentException("Pickup run " + (r + 1) + " is null.");
            }
            RunStop end = run.hub();
            if (end == null) {
                throw new IllegalArgumentException("Pickup run " + (r + 1) + " has no hub. End it with to(hub, mode).");
            }
            if (hub != null && !samePlace(hub, end.waypoint())) {
                throw new IllegalArgumentException(
                        "Pickup run " + (r + 1) + " ends at " + describe(end.waypoint()) + ", but pickup run 1 ends at "
                                + describe(hub) + ". Every pickup run must end at the same hub.");
            }
            if (hub == null) {
                hub = end.waypoint();
            }

            String name = Integer.toString(r + 1);
            List<RunStop> stops = run.stops();
            for (int i = 0; i < stops.size(); i++) {
                RunStop from = stops.get(i);
                RunStop next = i + 1 < stops.size() ? stops.get(i + 1) : end;
                legs.add(new MovementLeg(
                        from.waypoint().location(),
                        next.waypoint().location(),
                        next.mode(),
                        LegKind.PICKUP,
                        from.waypoint().kind(),
                        next.waypoint().kind())
                        .withRun(name)
                        .withStopKg(from.kg())
                        .withStopTeu(from.teu()));
            }
        }

        return new MovementPlan(hub, legs, false);
    }

    /**
     * Adds a first-mile pickup leg. Calling it again before any other leg makes one pickup run with several stops,
     * such as a milk run. Use {@link #fromPickups(PickupRun...)} for pickups by separate trucks.
     */
    public MovementPlan pickupTo(Waypoint destination, TransportMode by) {
        for (MovementLeg leg : legs) {
            if (leg.kind() != LegKind.PICKUP || leg.run() != null) {
                throw new IllegalStateException(
                        "Pickup legs must be the first legs in a movement plan, and pickupTo cannot follow fromPickups.");
            }
        }
        return append(destination, by, LegKind.PICKUP, false);
    }

    /** Adds a main-carriage leg from the previous destination. */
    public MovementPlan thenTo(Waypoint destination, TransportMode by) {
        for (MovementLeg leg : legs) {
            if (leg.kind() == LegKind.DELIVERY) {
                throw new IllegalStateException("No leg can be added after the delivery leg.");
            }
        }
        return append(destination, by, LegKind.MAIN, false);
    }

    /**
     * Adds a final delivery leg. Calling it again makes one delivery run with several drops, a multi-drop. Use
     * {@link #deliverToEach(DeliveryRun...)} for deliveries by separate trucks.
     */
    public MovementPlan deliverTo(Waypoint destination, TransportMode by) {
        return append(destination, by, LegKind.DELIVERY, false);
    }

    /**
     * Adds one or more delivery runs, one per truck or other vehicle, each starting where the plan has reached, and
     * completes the plan. Runs are named "1", "2" and so on in the order given.
     */
    public MovementPlan deliverToEach(DeliveryRun... runs) {
        Objects.requireNonNull(runs, "runs");
        if (runs.length == 0) {
            throw new IllegalArgumentException("At least one delivery run is needed.");
        }
        if (complete || legs.stream().anyMatch(leg -> leg.kind() == LegKind.DELIVERY)) {
            throw new IllegalStateException("No leg can be added after the delivery leg.");
        }

        List<MovementLeg> extended = new ArrayList<>(legs);
        Waypoint last = current;
        for (int r = 0; r < runs.length; r++) {
            DeliveryRun run = runs[r];
            if (run == null) {
                throw new IllegalArgumentException("Delivery run " + (r + 1) + " is null.");
            }
            String name = Integer.toString(r + 1);
            Waypoint from = current;
            for (RunStop stop : run.stops()) {
                extended.add(new MovementLeg(
                        from.location(),
                        stop.waypoint().location(),
                        stop.mode(),
                        LegKind.DELIVERY,
                        from.kind(),
                        stop.waypoint().kind())
                        .withRun(name)
                        .withStopKg(stop.kg())
                        .withStopTeu(stop.teu()));
                from = stop.waypoint();
            }
            last = from;
        }

        return new MovementPlan(last, extended, true);
    }

    private MovementPlan append(Waypoint destination, TransportMode mode, LegKind kind, boolean completesPlan) {
        Objects.requireNonNull(destination, "destination");
        if (complete) {
            throw new IllegalStateException("No leg can be added after the delivery leg.");
        }
        Objects.requireNonNull(mode, "mode");

        MovementLeg leg = new MovementLeg(
                current.location(),
                destination.location(),
                mode,
                kind,
                current.kind(),
                destination.kind());
        List<MovementLeg> extended = new ArrayList<>(legs);
        extended.add(leg);
        return new MovementPlan(destination, extended, completesPlan);
    }

    // Codes compare without regard to case; otherwise coordinates compare as .NET's Coordinate equality does, where
    // 0.0 equals -0.0. A waypoint with neither is taken to match.
    private static boolean samePlace(Waypoint a, Waypoint b) {
        if (a.code() != null && b.code() != null) {
            return a.code().equalsIgnoreCase(b.code());
        }
        Coordinate ca = a.location().coordinate();
        Coordinate cb = b.location().coordinate();
        if (ca != null && cb != null) {
            return sameValue(ca.longitude(), cb.longitude()) && sameValue(ca.latitude(), cb.latitude());
        }
        return true;
    }

    private static boolean sameValue(double a, double b) {
        return a == b || (Double.isNaN(a) && Double.isNaN(b));
    }

    private static String describe(Waypoint waypoint) {
        return waypoint.location().toString();
    }
}
