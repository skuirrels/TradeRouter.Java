package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.movements.LegKind;
import io.github.skuirrels.traderouter.movements.MovementLeg;
import io.github.skuirrels.traderouter.movements.MovementRequest;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Works out the load on every leg of a movement from the cargo handled at each pickup and delivery stop. A pickup
 * leg's stop is its start, where cargo is collected; a delivery leg's stop is its end, where cargo is dropped. So the
 * load grows along a pickup run and shrinks along a delivery run. Stops without a weight share equally whatever is
 * left of the movement's weight.
 */
final class MovementCargo {
    // Stated weights may exceed the movement total by rounding without being an error.
    private static final double TOLERANCE_KG = 0.5;

    /**
     * The cargo a leg is charged on. {@code fromMovement} legs use the movement's stated cargo exactly as every
     * earlier release did; the others carry a load worked out from the stops of their run.
     */
    record LegCargo(Double kg, Double teu, boolean fromMovement, boolean evenSplit) {
    }

    private record SideTotals(Double kg, Double teu, boolean evenSplit, boolean estimated) {
    }

    private MovementCargo() {
    }

    static LegCargo[] resolve(MovementRequest request, MovementTopology topology) {
        List<MovementLeg> legs = request.getLegs();
        Double movementKg = request.getCargoTonnes() == null ? null : request.getCargoTonnes() * 1000.0;
        LegCargo[] cargo = new LegCargo[legs.size()];
        Arrays.fill(cargo, new LegCargo(movementKg, request.getCargoTeu(), true, false));

        Double estimatedKg = movementKg != null
                ? movementKg
                : request.getCargoTeu() == null ? null : request.getCargoTeu() * request.getEmissions().getAverageTonnesPerTeu() * 1000.0;

        SideTotals pickup = resolveSide(legs, topology.pickupRuns(), LegKind.PICKUP, movementKg, estimatedKg,
                movementKg == null, cargo);

        // Main carriage carries the movement's cargo. Without one, it carries everything collected.
        boolean noMovementCargo = request.getCargoTonnes() == null && request.getCargoTeu() == null;
        LegCargo collected = noMovementCargo && pickup != null && (pickup.kg() != null || pickup.teu() != null)
                ? new LegCargo(pickup.kg(), pickup.teu(), false, pickup.evenSplit())
                : null;
        if (collected != null) {
            for (int index : topology.mainLegs()) {
                cargo[index] = collected;
            }
        }

        // Deliveries cannot drop more than main carriage brought: the movement's weight, else the weight collected.
        // A collected weight estimated from the TEU count is shared among delivery stops but never limits them.
        Double mainKg = movementKg != null
                ? movementKg
                : pickup != null && !pickup.estimated() ? pickup.kg() : null;
        Double deliveryPool = mainKg != null ? mainKg : pickup != null && pickup.kg() != null ? pickup.kg() : estimatedKg;
        SideTotals delivery = resolveSide(legs, topology.deliveryRuns(), LegKind.DELIVERY, mainKg, deliveryPool,
                mainKg == null, cargo);

        if (!topology.mainLegs().isEmpty() && collected == null && noMovementCargo
                && delivery != null && (delivery.kg() != null || delivery.teu() != null)) {
            // Nothing was collected or stated for the movement, so main carriage carries everything dropped.
            LegCargo main = new LegCargo(delivery.kg(), delivery.teu(), false, delivery.evenSplit());
            for (int index : topology.mainLegs()) {
                cargo[index] = main;
            }
        }

        return cargo;
    }

    /**
     * Fills in the load on every leg of one side and returns the side's total, or null when the side uses the
     * movement's cargo unchanged. {@code limitKg} is the stated weight the side's stops may not exceed; {@code poolKg}
     * is the weight shared among stops without one, and {@code poolIsEstimate} says it was estimated from the TEU
     * count rather than stated.
     */
    private static SideTotals resolveSide(
            List<MovementLeg> legs,
            List<MovementTopology.Run> runs,
            LegKind side,
            Double limitKg,
            Double poolKg,
            boolean poolIsEstimate,
            LegCargo[] cargo) {
        List<Integer> stops = new ArrayList<>();
        for (MovementTopology.Run run : runs) {
            stops.addAll(run.legs());
        }
        if (stops.isEmpty()) {
            return null;
        }

        boolean anyKg = stops.stream().anyMatch(i -> legs.get(i).stopKg() != null);
        boolean anyTeu = stops.stream().anyMatch(i -> legs.get(i).stopTeu() != null);

        // A single pickup or delivery with no stop cargo is the shape every earlier release supported, and keeps the
        // movement's cargo exactly as before.
        if (!anyKg && !anyTeu && stops.size() == 1) {
            return null;
        }

        String name = side.wireString();
        double statedKg = 0.0;
        int missing = 0;
        for (int i : stops) {
            Double stopKg = legs.get(i).stopKg();
            statedKg += stopKg != null ? stopKg : 0.0;
            if (stopKg == null) {
                missing++;
            }
        }

        if (limitKg != null && statedKg > limitKg + TOLERANCE_KG) {
            throw new IllegalArgumentException(
                    "The " + name + " stops add up to " + formatN0(statedKg) + " kg, more than the " + formatN0(limitKg)
                            + " kg the movement carries.");
        }

        Double shareKg = null;
        if (missing > 0) {
            if (anyKg && limitKg == null) {
                throw new IllegalArgumentException(
                        missing + " " + name + " stop" + (missing == 1 ? " has" : "s have") + " no weight, and the movement has no total weight "
                                + "to share among them. Give every stop a weight, or set the movement's cargo weight.");
            }

            Double pool = anyKg ? limitKg : poolKg;
            if (pool != null) {
                double total = pool;
                // Stops left with nothing to carry are almost certainly a data mistake, not empty collections.
                if (anyKg && total - statedKg <= TOLERANCE_KG) {
                    throw new IllegalArgumentException(
                            "The " + name + " stops with a weight add up to " + formatN0(statedKg) + " kg, leaving nothing of the "
                                    + formatN0(total) + " kg the movement carries for " + missing + " stop" + (missing == 1 ? "" : "s")
                                    + " without one.");
                }
                shareKg = (total - statedKg) / missing;
            }
        }

        // Only a weight shared among two or more stops is an even split; one stop given the whole remainder is not.
        boolean splitShares = shareKg != null && stops.size() > 1;

        Double sideKg = 0.0;
        double sideTeu = 0.0;
        boolean sideSplit = false;
        for (MovementTopology.Run run : runs) {
            // A pickup leg leaves its stop with everything collected so far; a delivery leg arrives at its stop with
            // everything still to drop on the run.
            List<Integer> order = run.legs();
            if (side != LegKind.PICKUP) {
                order = new ArrayList<>(order);
                Collections.reverse(order);
            }
            Double kg = 0.0;
            Double teu = null;
            boolean split = false;
            for (int index : order) {
                MovementLeg leg = legs.get(index);
                Double stopKg = leg.stopKg() != null ? leg.stopKg() : shareKg;
                kg = kg == null || stopKg == null ? null : kg + stopKg;
                if (leg.stopTeu() != null) {
                    teu = (teu != null ? teu : 0.0) + leg.stopTeu();
                }
                split |= leg.stopKg() == null && splitShares;
                cargo[index] = new LegCargo(kg, teu, false, split);
            }

            sideKg = sideKg == null || kg == null ? null : sideKg + kg;
            sideTeu += teu != null ? teu : 0.0;
            sideSplit |= split;
        }

        boolean estimated = shareKg != null && !anyKg && poolIsEstimate;
        return new SideTotals(sideKg, anyTeu ? sideTeu : null, sideSplit, estimated);
    }

    /**
     * Formats a number with thousands separators and no decimals, as the .NET "N0" format does. .NET rounds an exact
     * half to even, so 2,480.5 is "2,480"; {@code String.format} would round it up.
     */
    private static String formatN0(double value) {
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        return format.format(value);
    }
}
