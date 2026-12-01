package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.movements.LegKind;
import io.github.skuirrels.traderouter.movements.MovementLeg;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The shape of a movement: its pickup runs, main-carriage legs and delivery runs, and which legs each leg follows.
 * A movement without named runs and with at most one pickup and one delivery leg is the single chain every earlier
 * release accepted, and each of its legs follows the one before it.
 */
final class MovementTopology {
    /** One pickup or delivery run: the zero-based indices of its legs, in travel order. */
    record Run(LegKind kind, String name, List<Integer> legs) {
        int lastLeg() {
            return legs.get(legs.size() - 1);
        }
    }

    private final List<Run> pickupRuns;
    private final List<Integer> mainLegs;
    private final List<Run> deliveryRuns;
    private final List<List<Integer>> predecessors;
    private final List<Run> runOf;

    private MovementTopology(List<Run> pickupRuns, List<Integer> mainLegs, List<Run> deliveryRuns, int legCount) {
        this.pickupRuns = Collections.unmodifiableList(pickupRuns);
        this.mainLegs = Collections.unmodifiableList(mainLegs);
        this.deliveryRuns = Collections.unmodifiableList(deliveryRuns);

        List<List<Integer>> predecessorList = new ArrayList<>(legCount);
        List<Run> runList = new ArrayList<>(legCount);
        for (int i = 0; i < legCount; i++) {
            predecessorList.add(List.of());
            runList.add(null);
        }

        List<Integer> pickupEnds = pickupRuns.stream().map(Run::lastLeg).toList();
        for (Run run : pickupRuns) {
            for (int j = 0; j < run.legs().size(); j++) {
                runList.set(run.legs().get(j), run);
                if (j > 0) {
                    predecessorList.set(run.legs().get(j), List.of(run.legs().get(j - 1)));
                }
            }
        }

        for (int j = 0; j < mainLegs.size(); j++) {
            predecessorList.set(mainLegs.get(j), j == 0 ? pickupEnds : List.of(mainLegs.get(j - 1)));
        }

        List<Integer> deliveryStart = !mainLegs.isEmpty() ? List.of(mainLegs.get(mainLegs.size() - 1)) : pickupEnds;
        for (Run run : deliveryRuns) {
            for (int j = 0; j < run.legs().size(); j++) {
                runList.set(run.legs().get(j), run);
                predecessorList.set(run.legs().get(j), j == 0 ? deliveryStart : List.of(run.legs().get(j - 1)));
            }
        }

        this.predecessors = Collections.unmodifiableList(predecessorList);
        this.runOf = Collections.unmodifiableList(runList);
    }

    List<Run> pickupRuns() {
        return pickupRuns;
    }

    List<Integer> mainLegs() {
        return mainLegs;
    }

    List<Run> deliveryRuns() {
        return deliveryRuns;
    }

    /** For each leg, the legs it continues from: the previous leg of its run, or the legs meeting at the hub. */
    List<List<Integer>> predecessors() {
        return predecessors;
    }

    /** For each leg, the run it belongs to, or null for a main-carriage leg. */
    List<Run> runOf() {
        return runOf;
    }

    /** Whether the movement is one chain of legs: at most one pickup run and one delivery run. */
    boolean isChain() {
        return pickupRuns.size() <= 1 && deliveryRuns.size() <= 1;
    }

    /**
     * Reads the shape of a list of legs, throwing {@link IllegalArgumentException} when pickup legs do not all come
     * first, delivery legs do not all come last, a run's legs are not consecutive, or a main-carriage leg names a
     * run or a stop cargo. Legs are not checked for null here; validation has done that.
     */
    static MovementTopology build(List<MovementLeg> legs) {
        List<Run> pickupRuns = new ArrayList<>();
        List<Integer> mainLegs = new ArrayList<>();
        List<Run> deliveryRuns = new ArrayList<>();
        int phase = 0; // 0 pickups, 1 main carriage, 2 deliveries

        for (int i = 0; i < legs.size(); i++) {
            MovementLeg leg = legs.get(i);
            int sequence = i + 1;
            if (leg.run() != null && isBlank(leg.run())) {
                throw new IllegalArgumentException("Movement leg " + sequence + " has a blank run name.");
            }
            validateStopCargo(leg.stopKg(), sequence, "weight");
            validateStopCargo(leg.stopTeu(), sequence, "TEU count");

            switch (leg.kind()) {
                case PICKUP -> {
                    if (phase > 0) {
                        throw new IllegalArgumentException(
                                "Pickup leg " + sequence + " must come before every main-carriage and delivery leg.");
                    }
                    addToRun(pickupRuns, LegKind.PICKUP, leg.run(), i);
                }
                case MAIN -> {
                    if (phase > 1) {
                        throw new IllegalArgumentException(
                                "Delivery leg " + (sequence - 1) + " must come after every pickup and main-carriage leg.");
                    }
                    if (leg.run() != null) {
                        throw new IllegalArgumentException(
                                "Main-carriage leg " + sequence + " cannot belong to a run; only pickup and delivery legs can.");
                    }
                    if (leg.stopKg() != null || leg.stopTeu() != null) {
                        throw new IllegalArgumentException(
                                "Main-carriage leg " + sequence + " cannot carry stop cargo; it takes its cargo from the movement.");
                    }
                    phase = 1;
                    mainLegs.add(i);
                }
                default -> {
                    phase = 2;
                    addToRun(deliveryRuns, LegKind.DELIVERY, leg.run(), i);
                }
            }
        }

        return new MovementTopology(pickupRuns, mainLegs, deliveryRuns, legs.size());
    }

    private static void addToRun(List<Run> runs, LegKind kind, String name, int index) {
        if (!runs.isEmpty() && Objects.equals(runs.get(runs.size() - 1).name(), name)) {
            runs.get(runs.size() - 1).legs().add(index);
            return;
        }

        for (Run run : runs) {
            if (Objects.equals(run.name(), name)) {
                String label = name == null ? "unnamed" : "\"" + name + "\"";
                throw new IllegalArgumentException(
                        "The legs of " + kind.wireString() + " run " + label + " must be consecutive; leg " + (index + 1)
                                + " is separated from the rest of its run.");
            }
        }

        List<Integer> legs = new ArrayList<>();
        legs.add(index);
        runs.add(new Run(kind, name, legs));
    }

    private static void validateStopCargo(Double value, int sequence, String what) {
        if (value != null && (!Double.isFinite(value) || value <= 0)) {
            throw new IllegalArgumentException(
                    "Stop " + what + " on movement leg " + sequence + " must be finite and positive. Received: " + value);
        }
    }

    // .NET string.IsNullOrWhiteSpace: every character is whitespace as char.IsWhiteSpace defines it.
    private static boolean isBlank(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!RoadLegs.isNetWhiteSpace(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
