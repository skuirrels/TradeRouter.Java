package io.github.skuirrels.traderouter.movements;

import java.util.List;

/**
 * Routed result for one pickup or delivery run: the legs one truck, or other vehicle, covers between the hub and its
 * stops.
 */
public final class RunResult {
    private final LegKind kind;
    private final String name;
    private final List<LegResult> legs;
    private final double length;
    private final double transitHours;
    private final double co2eKgPerTonne;
    private final Double co2eKg;

    RunResult(LegKind kind, String name, List<LegResult> legs) {
        this.kind = kind;
        this.name = name;
        this.legs = List.copyOf(legs);

        double lengthSum = 0.0;
        double transitSum = 0.0;
        double perTonneSum = 0.0;
        double co2eSum = 0.0;
        boolean anyAbsolute = false;
        for (LegResult leg : this.legs) {
            lengthSum += leg.length();
            transitSum += leg.transitHours();
            perTonneSum += leg.co2eKgPerTonne();
            if (leg.co2eKg() != null) {
                co2eSum += leg.co2eKg();
                anyAbsolute = true;
            }
        }
        this.length = lengthSum;
        this.transitHours = transitSum;
        this.co2eKgPerTonne = perTonneSum;
        this.co2eKg = anyAbsolute ? co2eSum : null;
    }

    /** {@link LegKind#PICKUP} or {@link LegKind#DELIVERY}. */
    public LegKind kind() {
        return kind;
    }

    /** The run's name, or null for the unnamed run. */
    public String name() {
        return name;
    }

    /** The run's legs in travel order. */
    public List<LegResult> legs() {
        return legs;
    }

    /** Sum of the run's leg lengths. */
    public double length() {
        return length;
    }

    /** Modelled minimum hours for the run. */
    public double transitHours() {
        return transitHours;
    }

    /** Sum of the run's leg CO2e per tonne of cargo, in kilograms. */
    public double co2eKgPerTonne() {
        return co2eKgPerTonne;
    }

    /** Sum of the run's leg CO2e in kilograms when its legs have a cargo weight or TEU count, or null. */
    public Double co2eKg() {
        return co2eKg;
    }
}
