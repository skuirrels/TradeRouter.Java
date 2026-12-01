package io.github.skuirrels.traderouter.movements;

import io.github.skuirrels.traderouter.geojson.GeoJsonFeature;
import io.github.skuirrels.traderouter.geojson.GeoJsonFeatureCollection;
import io.github.skuirrels.traderouter.geojson.MovementProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

/**
 * Routed result for a whole movement.
 */
public final class MovementResult {
    private final List<LegResult> legs;
    private final String units;
    private final double totalLength;
    private final double totalDurationHours;
    private final double totalPortHours;
    private final double totalOperationalAllowanceHours;
    private final double totalConnectionHours;
    private final double totalRailTerminalHours;
    private final double totalRailInterchangeHours;
    private final double totalBorderHours;
    private final double totalTransitHours;
    private final Map<TransportMode, Double> lengthByMode;
    private final double totalCo2eKgPerTonne;
    private final Double cargoTonnes;
    private final Double cargoTeu;
    private final Double totalCo2eKg;
    private final List<Integer> criticalPath;
    private final List<RunResult> runs;

    /**
     * Creates a movement result and computes its totals. Pickup and delivery legs are grouped into runs by their
     * {@link MovementLeg#run()} names. Instances are normally created by the engine.
     */
    public MovementResult(List<LegResult> legs, String units, Double cargoTonnes, Double cargoTeu) {
        this.legs = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(legs, "legs")));
        this.units = Objects.requireNonNull(units, "units");
        this.cargoTonnes = cargoTonnes;
        this.cargoTeu = cargoTeu;
        this.runs = Collections.unmodifiableList(buildRuns(this.legs));

        // Time follows the slowest run on each side; CO2e per tonne follows the highest-emitting one. The first run
        // wins a tie, so a movement that is one chain takes every leg in order.
        List<LegResult> critical = pathThrough(
                slowest(runs, LegKind.PICKUP, RunResult::transitHours),
                slowest(runs, LegKind.DELIVERY, RunResult::transitHours));
        List<Integer> criticalSequences = new ArrayList<>(critical.size());
        for (LegResult leg : critical) {
            criticalSequences.add(leg.sequence());
        }
        this.criticalPath = Collections.unmodifiableList(criticalSequences);

        // Summed in leg order, as earlier releases did, so a chain's total is unchanged to the last digit.
        double totalCo2ePerTonne = 0.0;
        for (LegResult leg : pathThrough(
                slowest(runs, LegKind.PICKUP, RunResult::co2eKgPerTonne),
                slowest(runs, LegKind.DELIVERY, RunResult::co2eKgPerTonne))) {
            totalCo2ePerTonne += leg.co2eKgPerTonne();
        }

        double totalLengthSum = 0.0;
        double totalCo2e = 0.0;
        boolean anyAbsolute = false;
        Map<TransportMode, Double> byMode = new EnumMap<>(TransportMode.class);
        for (LegResult leg : this.legs) {
            totalLengthSum += leg.length();
            if (leg.co2eKg() != null) {
                totalCo2e += leg.co2eKg();
                anyAbsolute = true;
            }
            byMode.merge(leg.leg().mode(), leg.length(), Double::sum);
        }

        double totalHours = 0.0;
        double totalPort = 0.0;
        double totalOperationalAllowance = 0.0;
        double totalConnection = 0.0;
        double totalRailTerminal = 0.0;
        double totalRailInterchange = 0.0;
        double totalBorder = 0.0;
        double totalTransit = 0.0;
        for (LegResult leg : critical) {
            totalHours += leg.durationHours();
            totalPort += leg.portHours();
            totalOperationalAllowance += leg.operationalAllowanceHours();
            totalConnection += leg.connectionHours();
            totalRailTerminal += leg.railTerminalHours();
            totalRailInterchange += leg.railInterchangeHours();
            totalBorder += leg.borderHours();
            totalTransit += leg.transitHours();
        }

        this.totalLength = totalLengthSum;
        this.totalDurationHours = totalHours;
        this.totalPortHours = totalPort;
        this.totalOperationalAllowanceHours = totalOperationalAllowance;
        this.totalConnectionHours = totalConnection;
        this.totalRailTerminalHours = totalRailTerminal;
        this.totalRailInterchangeHours = totalRailInterchange;
        this.totalBorderHours = totalBorder;
        this.totalTransitHours = totalTransit;
        this.lengthByMode = Collections.unmodifiableMap(byMode);
        this.totalCo2eKgPerTonne = totalCo2ePerTonne;
        this.totalCo2eKg = anyAbsolute ? totalCo2e : null;
    }

    /**
     * Groups pickup and delivery legs into runs: each side's legs join the side's last run when they share its name,
     * as the engine reads them, so pickup runs come first and delivery runs after, in leg order.
     */
    private static List<RunResult> buildRuns(List<LegResult> legs) {
        List<List<LegResult>> pickups = new ArrayList<>();
        List<List<LegResult>> deliveries = new ArrayList<>();
        for (LegResult leg : legs) {
            LegKind kind = leg.leg().kind();
            if (kind == LegKind.MAIN) {
                continue;
            }
            List<List<LegResult>> side = kind == LegKind.PICKUP ? pickups : deliveries;
            if (!side.isEmpty() && Objects.equals(side.get(side.size() - 1).get(0).run(), leg.run())) {
                side.get(side.size() - 1).add(leg);
            } else {
                List<LegResult> run = new ArrayList<>();
                run.add(leg);
                side.add(run);
            }
        }

        List<RunResult> runs = new ArrayList<>(pickups.size() + deliveries.size());
        for (List<LegResult> run : pickups) {
            runs.add(new RunResult(LegKind.PICKUP, run.get(0).run(), run));
        }
        for (List<LegResult> run : deliveries) {
            runs.add(new RunResult(LegKind.DELIVERY, run.get(0).run(), run));
        }
        return runs;
    }

    /** The legs of a path through the movement: one pickup run, main carriage, then one delivery run. */
    private List<LegResult> pathThrough(RunResult pickup, RunResult delivery) {
        List<LegResult> path = new ArrayList<>(legs.size());
        if (pickup != null) {
            path.addAll(pickup.legs());
        }
        for (LegResult leg : legs) {
            if (leg.leg().kind() == LegKind.MAIN) {
                path.add(leg);
            }
        }
        if (delivery != null) {
            path.addAll(delivery.legs());
        }
        return path;
    }

    private static RunResult slowest(List<RunResult> runs, LegKind kind, ToDoubleFunction<RunResult> measure) {
        RunResult best = null;
        for (RunResult run : runs) {
            if (run.kind() == kind && (best == null || measure.applyAsDouble(run) > measure.applyAsDouble(best))) {
                best = run;
            }
        }
        return best;
    }

    /** Per-leg results in order. */
    public List<LegResult> legs() {
        return legs;
    }

    /** Unit identifier shared by every length in the result. */
    public String units() {
        return units;
    }

    /** Sum of leg lengths. */
    public double totalLength() {
        return totalLength;
    }

    /** Sum of leg travelling hours along {@link #criticalPath()}. */
    public double totalDurationHours() {
        return totalDurationHours;
    }

    /** Sum of port hours across sea legs along {@link #criticalPath()}. */
    public double totalPortHours() {
        return totalPortHours;
    }

    /** Sum of sea-service operational allowances along {@link #criticalPath()}. */
    public double totalOperationalAllowanceHours() {
        return totalOperationalAllowanceHours;
    }

    /** Sum of transshipment connection hours along {@link #criticalPath()}. */
    public double totalConnectionHours() {
        return totalConnectionHours;
    }

    /** Sum of rail terminal hours along {@link #criticalPath()}. */
    public double totalRailTerminalHours() {
        return totalRailTerminalHours;
    }

    /** Sum of rail interchange hours along {@link #criticalPath()}. */
    public double totalRailInterchangeHours() {
        return totalRailInterchangeHours;
    }

    /** Sum of rail border-crossing hours along {@link #criticalPath()}. */
    public double totalBorderHours() {
        return totalBorderHours;
    }

    /**
     * Modelled minimum hours for the movement: the slowest pickup run, then main carriage, then the slowest delivery
     * run. For a movement that is one chain of legs, this is the sum over every leg.
     */
    public double totalTransitHours() {
        return totalTransitHours;
    }

    /**
     * One-based sequences of the legs the time totals are taken along: every leg of a movement that is one chain,
     * otherwise the slowest pickup run, main carriage and the slowest delivery run.
     */
    public List<Integer> criticalPath() {
        return criticalPath;
    }

    /** The movement's pickup runs, then its delivery runs, in leg order. */
    public List<RunResult> runs() {
        return runs;
    }

    /** Length per transport mode. */
    public Map<TransportMode, Double> lengthByMode() {
        return lengthByMode;
    }

    /**
     * CO2e per tonne of cargo, in kilograms, along the highest-emitting path: the pickup run with the most CO2e per
     * tonne, then main carriage, then the delivery run with the most. A tonne of cargo travels only one pickup and one
     * delivery run, so the runs are not added together. For a movement that is one chain of legs, this is the sum
     * over every leg.
     */
    public double totalCo2eKgPerTonne() {
        return totalCo2eKgPerTonne;
    }

    /** Cargo weight in tonnes when stated on the request, or null. */
    public Double cargoTonnes() {
        return cargoTonnes;
    }

    /** Container count in TEU when stated on the request, or null. */
    public Double cargoTeu() {
        return cargoTeu;
    }

    /**
     * Sum of CO2e in kilograms over every leg, when a cargo weight, TEU count or stop weight gives one, or null.
     */
    public Double totalCo2eKg() {
        return totalCo2eKg;
    }

    /** Builds a GeoJSON FeatureCollection with one feature per leg and the totals as foreign members. */
    public GeoJsonFeatureCollection toFeatureCollection() {
        List<GeoJsonFeature> features = new ArrayList<>(legs.size());
        for (LegResult leg : legs) {
            features.add(leg.feature());
        }

        MovementProperties properties = new MovementProperties()
                .setTotalLength(totalLength)
                .setUnits(units)
                .setTotalDurationHours(totalDurationHours)
                .setTotalPortHours(totalPortHours)
                .setTotalOperationalAllowanceHours(totalOperationalAllowanceHours)
                .setTotalConnectionHours(totalConnectionHours)
                .setTotalRailTerminalHours(totalRailTerminalHours)
                .setTotalRailInterchangeHours(totalRailInterchangeHours)
                .setTotalBorderHours(totalBorderHours)
                .setTotalTransitHours(totalTransitHours)
                .setLegCount(legs.size())
                .setTotalCo2eKgPerTonne(totalCo2eKgPerTonne)
                .setCargoTonnes(cargoTonnes)
                .setCargoTeu(cargoTeu)
                .setTotalCo2eKg(totalCo2eKg);
        return new GeoJsonFeatureCollection(features, properties);
    }

    /** Serializes the movement as a compact GeoJSON FeatureCollection. */
    public String toJson() {
        return toJson(false);
    }

    /** Serializes the movement as a GeoJSON FeatureCollection, optionally indented. */
    public String toJson(boolean writeIndented) {
        return toFeatureCollection().toJson(writeIndented);
    }

    /**
     * Formats the complete movement as a human-readable text table with leg details, totals, transit time,
     * emissions, traversed choke points and short explanations of the emissions columns.
     */
    public String toText() {
        return toText(true);
    }

    /**
     * Formats the complete movement as a human-readable text table.
     *
     * @param includeExplanations whether to append short explanations of the emissions columns
     */
    public String toText(boolean includeExplanations) {
        return MovementTextFormatter.format(this, includeExplanations);
    }
}
