package io.github.skuirrels.traderouter.movements;

import java.util.Objects;

/** One stop on a pickup or delivery run, with the mode used to reach it and the cargo handled there. */
record RunStop(Waypoint waypoint, TransportMode mode, Double kg, Double teu) {
    static RunStop create(Waypoint stop, TransportMode by, Double kg, Double teu) {
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(by, "by");
        validateCargo(kg, teu);
        return new RunStop(stop, by, kg, teu);
    }

    static void validateCargo(Double kg, Double teu) {
        if (kg != null && (!Double.isFinite(kg) || kg <= 0)) {
            throw new IllegalArgumentException("Stop weight must be finite and positive. Received: " + kg);
        }
        if (teu != null && (!Double.isFinite(teu) || teu <= 0)) {
            throw new IllegalArgumentException("Stop TEU count must be finite and positive. Received: " + teu);
        }
    }
}
