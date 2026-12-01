package io.github.skuirrels.traderouter.movements;

import java.util.ArrayList;
import java.util.List;

/**
 * One delivery run: a truck, or other vehicle, leaving the hub where main carriage ends and dropping at one or more
 * stops. One drop is a direct delivery; several are a multi-drop, in the order given. Start a run with
 * {@link #firstDropAt(Waypoint, TransportMode)} and add drops with {@link #dropAt(Waypoint, TransportMode)}, then pass
 * runs to {@link MovementPlan#deliverToEach(DeliveryRun...)}. Instances are immutable.
 *
 * <p>.NET starts a run with the static {@code DropAt} and adds drops with a {@code DropAt} extension method. Java
 * cannot give a class a static and an instance method with the same parameters, and lets a static method be called
 * through an instance, so the starter has its own name and a chained {@code dropAt} always adds a drop.
 */
public final class DeliveryRun {
    private final List<RunStop> stops;

    private DeliveryRun(List<RunStop> stops) {
        this.stops = List.copyOf(stops);
    }

    List<RunStop> stops() {
        return stops;
    }

    /**
     * Starts a delivery run with its first drop, with no stated cargo, reached from the hub by {@code by}.
     *
     * @param stop where the first drop is made
     * @param by mode used from the hub to this stop
     */
    public static DeliveryRun firstDropAt(Waypoint stop, TransportMode by) {
        return firstDropAt(stop, by, null, null);
    }

    /**
     * Starts a delivery run with its first drop, reached from the hub by {@code by}.
     *
     * @param stop where the first drop is made
     * @param by mode used from the hub to this stop
     * @param kg cargo weight dropped here, in kilograms, or null
     * @param teu containers dropped here, in TEU, for a full-container delivery, or null
     */
    public static DeliveryRun firstDropAt(Waypoint stop, TransportMode by, Double kg, Double teu) {
        return new DeliveryRun(List.of(RunStop.create(stop, by, kg, teu)));
    }

    /**
     * Adds another drop to the run, with no stated cargo, reached from the previous stop by {@code by}.
     *
     * @param stop where the next drop is made
     * @param by mode used from the previous stop to this one
     */
    public DeliveryRun dropAt(Waypoint stop, TransportMode by) {
        return dropAt(stop, by, null, null);
    }

    /**
     * Adds another drop to the run, reached from the previous stop by {@code by}.
     *
     * @param stop where the next drop is made
     * @param by mode used from the previous stop to this one
     * @param kg cargo weight dropped here, in kilograms, or null
     * @param teu containers dropped here, in TEU, for a full-container delivery, or null
     */
    public DeliveryRun dropAt(Waypoint stop, TransportMode by, Double kg, Double teu) {
        List<RunStop> extended = new ArrayList<>(stops);
        extended.add(RunStop.create(stop, by, kg, teu));
        return new DeliveryRun(extended);
    }
}
