package io.github.skuirrels.traderouter.movements;

import io.github.skuirrels.traderouter.geojson.GeoJsonFeature;
import io.github.skuirrels.traderouter.geojson.TradeRouterProperties;

import java.util.Objects;

/**
 * Routed result for one leg of a movement.
 */
public final class LegResult {
    private final int sequence;
    private final MovementLeg leg;
    private final ResolvedLocation from;
    private final ResolvedLocation to;
    private final GeoJsonFeature feature;
    private final Double cargoKg;
    private final Double cargoTeu;

    /** Creates a leg result with no cargo. Instances are normally created by the engine. */
    public LegResult(int sequence, MovementLeg leg, ResolvedLocation from, ResolvedLocation to, GeoJsonFeature feature) {
        this(sequence, leg, from, to, feature, null, null);
    }

    /** Creates a leg result charged on the given cargo. Instances are normally created by the engine. */
    public LegResult(
            int sequence,
            MovementLeg leg,
            ResolvedLocation from,
            ResolvedLocation to,
            GeoJsonFeature feature,
            Double cargoKg,
            Double cargoTeu) {
        this.sequence = sequence;
        this.leg = Objects.requireNonNull(leg, "leg");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.feature = Objects.requireNonNull(feature, "feature");
        this.cargoKg = cargoKg;
        this.cargoTeu = cargoTeu;
    }

    /** 1-based position of the leg in the movement. */
    public int sequence() {
        return sequence;
    }

    /** The leg as requested. */
    public MovementLeg leg() {
        return leg;
    }

    /** Resolved start location. */
    public ResolvedLocation from() {
        return from;
    }

    /** Resolved end location. */
    public ResolvedLocation to() {
        return to;
    }

    /** Route geometry and properties for the leg. */
    public GeoJsonFeature feature() {
        return feature;
    }

    private TradeRouterProperties properties() {
        return feature.properties();
    }

    /** Leg length in the movement's units. */
    public double length() {
        return properties().getLength();
    }

    /** Travelling time in hours, calculated according to the request's duration policy. */
    public double durationHours() {
        return properties().getDurationHours();
    }

    /** Port time in hours: dwell at each end of a sea leg, zero for road, rail and air. */
    public double portHours() {
        return orZero(properties().getPortHours());
    }

    /** Normal sea-service operational allowance in hours, zero for non-sea legs. */
    public double operationalAllowanceHours() {
        return orZero(properties().getOperationalAllowanceHours());
    }

    /** Transshipment connection time before this leg in hours. */
    public double connectionHours() {
        return orZero(properties().getConnectionHours());
    }

    /** Rail terminal time in hours: origin and destination dwell on a rail leg, zero for other modes. */
    public double railTerminalHours() {
        return orZero(properties().getRailTerminalHours());
    }

    /** Time for changes between Class I railroads on a rail leg in hours, zero for other modes. */
    public double railInterchangeHours() {
        return orZero(properties().getRailInterchangeHours());
    }

    /** Border-crossing time on a rail leg in hours, zero for other modes. */
    public double borderHours() {
        return orZero(properties().getBorderHours());
    }

    /** Modelled minimum time in hours, including all configured allowances. */
    public double transitHours() {
        Double transit = properties().getTransitHours();
        return transit != null ? transit : durationHours();
    }

    /** Well-to-wheel CO2e intensity applied, in grams per tonne-kilometre. */
    public double co2eGramsPerTonneKm() {
        return orZero(properties().getCo2eGramsPerTonneKm());
    }

    /** CO2e per tonne of cargo for this leg, in kilograms. */
    public double co2eKgPerTonne() {
        return orZero(properties().getCo2eKgPerTonne());
    }

    /**
     * CO2e rate per container in grams per TEU-kilometre, on sea, road and rail legs when the movement states a TEU
     * count, or null; see {@link TradeRouterProperties#getCo2eGramsPerTeuKm()}.
     */
    public Double co2eGramsPerTeuKm() {
        return properties().getCo2eGramsPerTeuKm();
    }

    /**
     * CO2e for this leg in kilograms when the leg has a cargo weight or TEU count, from the movement or from its
     * run's stops, or null.
     */
    public Double co2eKg() {
        return properties().getCo2eKg();
    }

    /**
     * Basis of {@link #co2eKg()}: "tonnes", "teu", or "teu_average_weight" when the leg was charged at the GLEC
     * average of 10 t per TEU (no weight given, or a road or rail leg whose stated weight is below that average);
     * "even_split" when the leg's load includes an equal share of the movement's weight given to stops that state
     * none; null without a cargo measurement.
     */
    public String co2eBasis() {
        return properties().getCo2eBasis();
    }

    /** Name of the pickup or delivery run the leg belongs to, or null when it has none. */
    public String run() {
        return leg.run();
    }

    /**
     * Cargo weight the leg was charged on, in kilograms: the load worked out from its run's stops, or the movement's
     * weight. Null when neither gives a weight.
     */
    public Double cargoKg() {
        return cargoKg;
    }

    /** Container count the leg was charged on, in TEU, or null when none applies. */
    public Double cargoTeu() {
        return cargoTeu;
    }

    private static double orZero(Double value) {
        return value == null ? 0.0 : value;
    }
}
