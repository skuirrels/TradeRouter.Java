package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.movements.DeliveryRun;
import io.github.skuirrels.traderouter.movements.LegKind;
import io.github.skuirrels.traderouter.movements.LegResult;
import io.github.skuirrels.traderouter.movements.MovementFormatException;
import io.github.skuirrels.traderouter.movements.MovementLeg;
import io.github.skuirrels.traderouter.movements.MovementParser;
import io.github.skuirrels.traderouter.movements.MovementPlan;
import io.github.skuirrels.traderouter.movements.MovementRequest;
import io.github.skuirrels.traderouter.movements.MovementResult;
import io.github.skuirrels.traderouter.movements.PickupRun;
import io.github.skuirrels.traderouter.movements.RoadRouteProvider;
import io.github.skuirrels.traderouter.movements.RoadRouteRequest;
import io.github.skuirrels.traderouter.movements.RoadRouteResult;
import io.github.skuirrels.traderouter.movements.RoadRouteStatus;
import io.github.skuirrels.traderouter.movements.RunResult;
import io.github.skuirrels.traderouter.movements.TransportMode;
import io.github.skuirrels.traderouter.movements.Waypoint;
import io.github.skuirrels.traderouter.movements.WaypointKind;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Port of TradeRouter.Net MultiStopMovementTests: several pickup and delivery runs in one movement. */
class MultiStopMovementTests {
    private static final double PRECISION = 1e-6;

    // Two pickup runs into Felixstowe, sea to Shanghai, two delivery runs out of Shanghai.
    private static MovementPlan consolidationPlan() {
        return consolidationPlan(450.0, 1200.0, 830.0);
    }

    private static MovementPlan consolidationPlan(Double kgA, Double kgB, Double kgC) {
        return MovementPlan
                .fromPickups(
                        // Run 1: single collection, GBMNC straight to the hub
                        PickupRun.firstCollectionAt(Waypoint.place("GBMNC"), kgA, null)
                                .to(Waypoint.port("GBFXT"), TransportMode.ROAD),

                        // Run 2: milk run, collects at GBBHM, then GBCVT, then to the hub
                        PickupRun.firstCollectionAt(Waypoint.place("GBBHM"), kgB, null)
                                .collectFrom(Waypoint.place("GBCVT"), TransportMode.ROAD, kgC, null)
                                .to(Waypoint.port("GBFXT"), TransportMode.ROAD))

                // Main carriage from the hub
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)

                .deliverToEach(
                        // Run 1: single drop, CNSHA straight to CNSZX
                        DeliveryRun.firstDropAt(Waypoint.place("CNSZX"), TransportMode.ROAD),

                        // Run 2: multi-drop, CNSHA to CNHGH, then on to CNNGB
                        DeliveryRun.firstDropAt(Waypoint.place("CNHGH"), TransportMode.ROAD)
                                .dropAt(Waypoint.place("CNNGB"), TransportMode.ROAD));
    }

    private static MovementResult calculate(MovementPlan plan) {
        return calculate(plan, null, null);
    }

    private static MovementResult calculate(MovementPlan plan, Double cargoTonnes, Double cargoTeu) {
        return DefaultTradeRouterEngine.getDefault().calculateMovement(new MovementRequest(new ArrayList<>(plan.legs()))
                .setCargoTonnes(cargoTonnes)
                .setCargoTeu(cargoTeu));
    }

    private static MovementResult calculate(List<MovementLeg> legs) {
        return DefaultTradeRouterEngine.getDefault().calculateMovement(new MovementRequest(new ArrayList<>(legs)));
    }

    // Formats a nullable number as .NET interpolation does: no trailing ".0", empty for null.
    private static String text(Double value) {
        return value == null ? "" : BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static RunResult max(MovementResult result, LegKind kind, ToDoubleFunction<RunResult> measure) {
        return result.runs().stream()
                .filter(run -> run.kind() == kind)
                .max(Comparator.comparingDouble(measure))
                .orElseThrow();
    }

    @Test
    void fromPickupsAndDeliverToEachBuildOneLegPerStopWithRunsAndStopCargo() {
        List<MovementLeg> legs = consolidationPlan().legs();

        assertThat(legs).extracting(leg -> leg.kind().displayName() + " " + (leg.run() == null ? "" : leg.run()) + " "
                        + leg.from().code() + "-" + leg.to().code() + " " + leg.mode().displayName() + " " + text(leg.stopKg()))
                .containsExactly(
                        "Pickup 1 GBMNC-GBFXT Road 450",
                        "Pickup 2 GBBHM-GBCVT Road 1200",
                        "Pickup 2 GBCVT-GBFXT Road 830",
                        "Main  GBFXT-CNSHA Sea ",
                        "Delivery 1 CNSHA-CNSZX Road ",
                        "Delivery 2 CNSHA-CNHGH Road ",
                        "Delivery 2 CNHGH-CNNGB Road ");
        assertThat(legs.get(0).fromKind()).isEqualTo(WaypointKind.PLACE);
        assertThat(legs.get(0).toKind()).isEqualTo(WaypointKind.PORT);
        assertThat(legs.get(4).fromKind()).isEqualTo(WaypointKind.PORT);
    }

    @Test
    void loadGrowsAlongMilkRunAndMainCarriesEverythingCollected() {
        MovementResult result = calculate(consolidationPlan());

        assertThat(result.legs().subList(0, 4)).extracting(LegResult::cargoKg).containsExactly(450.0, 1200.0, 2030.0, 2480.0);
        assertThat(result.legs().get(3).co2eBasis()).isEqualTo("tonnes");
        assertThat(result.legs().get(0).co2eKg()).isCloseTo(result.legs().get(0).co2eKgPerTonne() * 0.45, within(PRECISION));
    }

    @Test
    void deliveryStopsWithoutWeightShareMainCarriageEqually() {
        MovementResult result = calculate(consolidationPlan());

        double share = 2480.0 / 3;
        assertThat(result.legs().get(4).cargoKg()).isCloseTo(share, within(PRECISION));
        // The multi-drop leaves the hub with both drops.
        assertThat(result.legs().get(5).cargoKg()).isCloseTo(2 * share, within(PRECISION));
        assertThat(result.legs().get(6).cargoKg()).isCloseTo(share, within(PRECISION));
        assertThat(result.legs().subList(4, 7)).allSatisfy(leg -> assertThat(leg.co2eBasis()).isEqualTo("even_split"));
        assertThat(result.legs().subList(0, 4)).allSatisfy(leg -> assertThat(leg.co2eBasis()).isNotEqualTo("even_split"));
    }

    @Test
    void separatePickupsWithOnlyATotalWeightShareItEqually() {
        MovementPlan plan = MovementPlan
                .fromPickups(
                        PickupRun.firstCollectionAt(Waypoint.place("GBMNC")).to(Waypoint.port("GBFXT"), TransportMode.ROAD),
                        PickupRun.firstCollectionAt(Waypoint.place("GBBHM")).to(Waypoint.port("GBFXT"), TransportMode.ROAD),
                        PickupRun.firstCollectionAt(Waypoint.place("GBCVT")).to(Waypoint.port("GBFXT"), TransportMode.ROAD))
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverTo(Waypoint.place("CNSZX"), TransportMode.ROAD);

        MovementResult result = calculate(plan, 2.48, null);

        assertThat(result.legs().subList(0, 3)).allSatisfy(leg -> {
            assertThat(leg.cargoKg()).isCloseTo(2480.0 / 3, within(PRECISION));
            assertThat(leg.co2eBasis()).isEqualTo("even_split");
        });
        assertThat(result.legs().get(3).cargoKg()).isCloseTo(2480.0, within(PRECISION));
        // Main carriage uses the movement's cargo as before.
        assertThat(result.legs().get(3).feature().properties().getCargoKg()).isNull();
        // A single delivery keeps the movement's cargo.
        assertThat(result.legs().get(4).co2eBasis()).isEqualTo("tonnes");
        assertThat(result.legs().get(4).feature().properties().getCargoKg()).isNull();
    }

    @Test
    void missingStopWeightsShareTheRemainder() {
        MovementResult result = calculate(consolidationPlan(450.0, null, 830.0), 2.48, null);

        assertThat(result.legs().get(1).cargoKg()).isCloseTo(1200.0, within(PRECISION));
        assertThat(result.legs().get(1).co2eBasis()).isEqualTo("even_split");
        assertThat(result.legs().get(2).cargoKg()).isCloseTo(2030.0, within(PRECISION));
        assertThat(result.legs().get(0).co2eBasis()).isEqualTo("tonnes");
    }

    @Test
    void rejectsStopWeightsAboveTheMovementWeight() {
        assertThatThrownBy(() -> calculate(consolidationPlan(), 2.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The pickup stops add up to 2,480 kg, more than the 2,000 kg the movement carries.");
    }

    @Test
    void stopWeightMessagesRoundAnExactHalfToEvenAsDotNetDoes() {
        // Two stops of 1,240.25 kg add up to exactly 2,480.5 kg; .NET's N0 prints that as 2,480.
        MovementPlan plan = MovementPlan
                .fromPickups(
                        PickupRun.firstCollectionAt(Waypoint.place("GBMNC"), 1240.25, null).to(Waypoint.port("GBFXT"), TransportMode.ROAD),
                        PickupRun.firstCollectionAt(Waypoint.place("GBBHM"), 1240.25, null).to(Waypoint.port("GBFXT"), TransportMode.ROAD))
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA);

        assertThatThrownBy(() -> calculate(plan, 2.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The pickup stops add up to 2,480 kg, more than the 2,000 kg the movement carries.");
    }

    @Test
    void rejectsMissingStopWeightsWithNoTotalToShare() {
        assertThatThrownBy(() -> calculate(consolidationPlan(450.0, null, 830.0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("1 pickup stop has no weight, and the movement has no total weight");
    }

    @Test
    void rejectsDeliveriesAboveWhatWasCollected() {
        MovementPlan plan = MovementPlan
                .fromPickups(PickupRun.firstCollectionAt(Waypoint.place("GBMNC"), 500.0, null).to(Waypoint.port("GBFXT"), TransportMode.ROAD))
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverToEach(
                        DeliveryRun.firstDropAt(Waypoint.place("CNSZX"), TransportMode.ROAD, 400.0, null),
                        DeliveryRun.firstDropAt(Waypoint.place("CNHGH"), TransportMode.ROAD, 300.0, null));

        assertThatThrownBy(() -> calculate(plan))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The delivery stops add up to 700 kg, more than the 500 kg the movement carries.");
    }

    @Test
    void estimatedPickupWeightDoesNotLimitDeliveries() {
        // Only a TEU count is known, so the pickups share an estimate of 10 t; the stated deliveries add up to more.
        MovementPlan plan = MovementPlan
                .fromPickups(
                        PickupRun.firstCollectionAt(Waypoint.place("GBMNC")).to(Waypoint.port("GBFXT"), TransportMode.ROAD),
                        PickupRun.firstCollectionAt(Waypoint.place("GBBHM")).to(Waypoint.port("GBFXT"), TransportMode.ROAD))
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverToEach(
                        DeliveryRun.firstDropAt(Waypoint.place("CNHGH"), TransportMode.ROAD, 7000.0, null),
                        DeliveryRun.firstDropAt(Waypoint.place("CNNKG"), TransportMode.ROAD, 5000.0, null));

        MovementResult result = calculate(plan, null, 1.0);

        assertThat(result.legs().get(0).cargoKg()).isCloseTo(5000.0, within(PRECISION));
        assertThat(result.legs().get(3).cargoKg()).isEqualTo(7000.0);
        assertThat(result.legs().get(4).cargoKg()).isEqualTo(5000.0);
    }

    @Test
    void rejectsStopsLeftWithNothingToCarry() {
        assertThatThrownBy(() -> calculate(consolidationPlan(450.0, null, 2030.0), 2.48, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The pickup stops with a weight add up to 2,480 kg, leaving nothing of the 2,480 kg the movement carries for 1 stop without one.");
    }

    @Test
    void rejectsPickupRunsThatMissEachOtherBeforeCallingTheProvider() {
        AtomicInteger calls = new AtomicInteger();
        RoadRouteProvider provider = (RoadRouteRequest request) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(RoadRouteResult.builder(RoadRouteStatus.UNAVAILABLE, "counting").build());
        };
        MovementRequest request = new MovementRequest(new ArrayList<>(List.of(
                new MovementLeg("GBMNC", "GBFXT", TransportMode.ROAD, LegKind.PICKUP).withRun("1"),
                new MovementLeg("GBBHM", "GBSOU", TransportMode.ROAD, LegKind.PICKUP).withRun("2"))))
                .setRoadRouteProvider(provider);

        CompletableFuture<MovementResult> future = DefaultTradeRouterEngine.getDefault().calculateMovementAsync(request);

        assertThatThrownBy(future::join)
                .isInstanceOf(CompletionException.class)
                .cause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Every pickup run must end at the same place.");
        assertThat(calls.get()).isZero();
    }

    @Test
    void timeFollowsTheSlowestRunsAndDistanceCountsEveryLeg() {
        MovementResult result = calculate(consolidationPlan());

        RunResult slowestPickup = max(result, LegKind.PICKUP, RunResult::transitHours);
        RunResult slowestDelivery = max(result, LegKind.DELIVERY, RunResult::transitHours);
        List<LegResult> expected = Stream.of(slowestPickup.legs().stream(), Stream.of(result.legs().get(3)), slowestDelivery.legs().stream())
                .flatMap(legs -> legs)
                .toList();

        assertThat(result.criticalPath()).containsExactlyElementsOf(expected.stream().map(LegResult::sequence).toList());
        assertThat(result.criticalPath().size()).isLessThan(result.legs().size());
        assertThat(result.totalTransitHours()).isCloseTo(expected.stream().mapToDouble(LegResult::transitHours).sum(), within(PRECISION));
        assertThat(result.totalDurationHours()).isCloseTo(expected.stream().mapToDouble(LegResult::durationHours).sum(), within(PRECISION));
        assertThat(result.totalLength()).isCloseTo(result.legs().stream().mapToDouble(LegResult::length).sum(), within(PRECISION));
        assertThat(result.totalCo2eKg()).isCloseTo(result.legs().stream().mapToDouble(LegResult::co2eKg).sum(), within(PRECISION));
    }

    @Test
    void co2ePerTonneFollowsTheHighestEmittingRunOnEachSide() {
        MovementResult result = calculate(consolidationPlan());

        double pickup = max(result, LegKind.PICKUP, RunResult::co2eKgPerTonne).co2eKgPerTonne();
        double delivery = max(result, LegKind.DELIVERY, RunResult::co2eKgPerTonne).co2eKgPerTonne();

        assertThat(result.totalCo2eKgPerTonne())
                .isCloseTo(pickup + result.legs().get(3).co2eKgPerTonne() + delivery, within(PRECISION));
    }

    @Test
    void reportsEachRun() {
        MovementResult result = calculate(consolidationPlan());

        assertThat(result.runs()).extracting(run -> run.kind().displayName() + " " + run.name() + " " + run.legs().size())
                .containsExactly("Pickup 1 1", "Pickup 2 2", "Delivery 1 1", "Delivery 2 2");
        assertThat(result.runs().get(1).length())
                .isCloseTo(result.legs().get(1).length() + result.legs().get(2).length(), within(PRECISION));
        assertThat(result.runs().get(1).co2eKg())
                .isCloseTo(result.legs().get(1).co2eKg() + result.legs().get(2).co2eKg(), within(PRECISION));
    }

    @Test
    void writesRunAndLoadOnlyForRunLegs() {
        JsonNode json = new ObjectMapper().readTree(calculate(consolidationPlan()).toJson());
        JsonNode features = json.get("features");

        assertThat(features.get(2).get("properties").get("run").asString()).isEqualTo("2");
        assertThat(features.get(2).get("properties").get("cargo_kg").asDouble()).isCloseTo(2030.0, within(PRECISION));
        assertThat(features.get(3).get("properties").has("run")).isFalse();
    }

    @Test
    void singleChainJsonHasNoRunOrLoad() {
        MovementPlan plan = MovementPlan
                .from(Waypoint.place("GBMNC"))
                .pickupTo(Waypoint.port("GBFXT"), TransportMode.ROAD)
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverTo(Waypoint.place("CNSZX"), TransportMode.ROAD);

        MovementResult result = calculate(plan, 2.48, null);
        String json = result.toJson();

        assertThat(json).doesNotContain("\"run\"").doesNotContain("cargo_kg").doesNotContain("even_split");
        assertThat(result.criticalPath()).containsExactly(1, 2, 3);
        double sum = 0.0;
        for (LegResult leg : result.legs()) {
            sum += leg.transitHours();
        }
        assertThat(result.totalTransitHours()).isEqualTo(sum);
        assertThat(result.legs()).allSatisfy(leg -> assertThat(leg.cargoKg()).isCloseTo(2480.0, within(PRECISION)));
    }

    @Test
    void repeatedPickupToAndDeliverToBuildAMilkRunAndAMultiDrop() {
        MovementPlan plan = MovementPlan
                .from(Waypoint.place("GBBHM"))
                .pickupTo(Waypoint.place("GBCVT"), TransportMode.ROAD)
                .pickupTo(Waypoint.port("GBFXT"), TransportMode.ROAD)
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverTo(Waypoint.place("CNHGH"), TransportMode.ROAD)
                .deliverTo(Waypoint.place("CNNGB"), TransportMode.ROAD);

        MovementResult result = calculate(plan, 2.0, null);

        assertThat(result.runs()).extracting(run -> run.legs().size()).containsExactly(2, 2);
        assertThat(result.criticalPath()).containsExactly(1, 2, 3, 4, 5);
        assertThat(result.legs()).extracting(LegResult::cargoKg).containsExactly(1000.0, 2000.0, 2000.0, 2000.0, 1000.0);
    }

    @Test
    void fluentPlanRejectsOutOfOrderRuns() {
        MovementPlan pickups = MovementPlan.fromPickups(
                PickupRun.firstCollectionAt(Waypoint.place("GBMNC")).to(Waypoint.port("GBFXT"), TransportMode.ROAD));
        MovementPlan delivered = pickups.thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverToEach(DeliveryRun.firstDropAt(Waypoint.place("CNSZX"), TransportMode.ROAD));

        assertThatThrownBy(() -> pickups.pickupTo(Waypoint.port("GBLGP"), TransportMode.ROAD))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> delivered.deliverTo(Waypoint.place("CNHGH"), TransportMode.ROAD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("after the delivery leg");
        assertThatThrownBy(() -> delivered.thenTo(Waypoint.port("SGSIN"), TransportMode.SEA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("after the delivery leg");
        assertThatThrownBy(() -> MovementPlan.fromPickups(
                        PickupRun.firstCollectionAt(Waypoint.place("GBMNC")).to(Waypoint.port("GBFXT"), TransportMode.ROAD),
                        PickupRun.firstCollectionAt(Waypoint.place("GBBHM")).to(Waypoint.port("GBSOU"), TransportMode.ROAD)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Pickup run 2 ends at GBSOU, but pickup run 1 ends at GBFXT.");
        assertThatThrownBy(() -> MovementPlan.fromPickups(PickupRun.firstCollectionAt(Waypoint.place("GBMNC"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Pickup run 1 has no hub.");
    }

    @Test
    void chainedStopsWrittenAsInDotNetKeepEveryStop() {
        // .NET chains DropAt and CollectFrom; the same chain in Java must add stops, never start a new run.
        DeliveryRun drops = DeliveryRun.firstDropAt(Waypoint.place("CNHGH"), TransportMode.ROAD)
                .dropAt(Waypoint.place("CNNGB"), TransportMode.ROAD)
                .dropAt(Waypoint.place("CNSZX"), TransportMode.ROAD);
        PickupRun collections = PickupRun.firstCollectionAt(Waypoint.place("GBBHM"))
                .collectFrom(Waypoint.place("GBCVT"), TransportMode.ROAD)
                .to(Waypoint.port("GBFXT"), TransportMode.ROAD);

        MovementPlan plan = MovementPlan.fromPickups(collections)
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverToEach(drops);

        assertThat(plan.legs()).extracting(leg -> leg.from().code() + "-" + leg.to().code()).containsExactly(
                "GBBHM-GBCVT", "GBCVT-GBFXT", "GBFXT-CNSHA", "CNSHA-CNHGH", "CNHGH-CNNGB", "CNNGB-CNSZX");
    }

    @Test
    void runBuildersRejectInvalidStopCargo() {
        assertThatThrownBy(() -> PickupRun.firstCollectionAt(Waypoint.place("GBMNC"), 0.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Stop weight must be finite and positive.");
        assertThatThrownBy(() -> DeliveryRun.firstDropAt(Waypoint.place("CNSZX"), TransportMode.ROAD, null, Double.NaN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Stop TEU count must be finite and positive.");
        PickupRun ended = PickupRun.firstCollectionAt(Waypoint.place("GBMNC")).to(Waypoint.port("GBFXT"), TransportMode.ROAD);
        assertThatThrownBy(() -> ended.collectFrom(Waypoint.place("GBBHM"), TransportMode.ROAD))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ended.to(Waypoint.port("GBSOU"), TransportMode.ROAD))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAPickupRunThatMissesTheHub() {
        List<MovementLeg> legs = List.of(
                new MovementLeg("GBMNC", "GBFXT", TransportMode.ROAD, LegKind.PICKUP).withRun("1"),
                new MovementLeg("GBBHM", "GBSOU", TransportMode.ROAD, LegKind.PICKUP).withRun("2"),
                new MovementLeg("GBFXT", "CNSHA", TransportMode.SEA));

        assertThatThrownBy(() -> calculate(legs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Leg 3 starts at GBFXT, but leg 2 ends at GBSOU. Every pickup run must end");
    }

    @Test
    void rejectsARunWhoseLegsAreSplit() {
        List<MovementLeg> legs = List.of(
                new MovementLeg("GBBHM", "GBCVT", TransportMode.ROAD, LegKind.PICKUP).withRun("A"),
                new MovementLeg("GBMNC", "GBFXT", TransportMode.ROAD, LegKind.PICKUP).withRun("B"),
                new MovementLeg("GBCVT", "GBFXT", TransportMode.ROAD, LegKind.PICKUP).withRun("A"));

        assertThatThrownBy(() -> calculate(legs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The legs of pickup run \"A\" must be consecutive");
    }

    @Test
    void pickupRunsWithoutMainCarriageMustMeet() {
        List<MovementLeg> legs = List.of(
                new MovementLeg("GBMNC", "GBFXT", TransportMode.ROAD, LegKind.PICKUP).withRun("1"),
                new MovementLeg("GBBHM", "GBSOU", TransportMode.ROAD, LegKind.PICKUP).withRun("2"));

        assertThatThrownBy(() -> calculate(legs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Leg 2 ends at GBSOU, but leg 1 ends at GBFXT. Every pickup run must end at the same place.");
    }

    @Test
    void crossDockJoinsPickupRunsToDeliveryRuns() {
        MovementPlan plan = MovementPlan
                .fromPickups(
                        PickupRun.firstCollectionAt(Waypoint.place("GBMNC"), 300.0, null).to(Waypoint.place("GBBHM"), TransportMode.ROAD),
                        PickupRun.firstCollectionAt(Waypoint.place("GBLBA"), 200.0, null).to(Waypoint.place("GBBHM"), TransportMode.ROAD))
                .deliverToEach(
                        DeliveryRun.firstDropAt(Waypoint.place("GBCVT"), TransportMode.ROAD, 500.0, null));

        MovementResult result = calculate(plan);

        assertThat(result.legs()).extracting(LegResult::cargoKg).containsExactly(300.0, 200.0, 500.0);
        assertThat(result.criticalPath()).hasSize(2);
    }

    @Test
    void fullContainerDropIsChargedPerContainer() {
        MovementPlan plan = MovementPlan
                .from(Waypoint.port("GBFXT"))
                .thenTo(Waypoint.port("CNSHA"), TransportMode.SEA)
                .deliverToEach(
                        DeliveryRun.firstDropAt(Waypoint.place("CNSZX"), TransportMode.ROAD, 4000.0, 1.0),
                        DeliveryRun.firstDropAt(Waypoint.place("CNHGH"), TransportMode.ROAD, 500.0, null));

        MovementResult result = calculate(plan, 4.5, 1.0);

        assertThat(result.legs().get(1).cargoTeu()).isEqualTo(1.0);
        // A 4 t box still takes a whole truck slot.
        assertThat(result.legs().get(1).co2eBasis()).isEqualTo("teu_average_weight");
        // Loose cargo carries no container.
        assertThat(result.legs().get(2).cargoTeu()).isNull();
        assertThat(result.legs().get(2).co2eBasis()).isEqualTo("tonnes");
    }

    @Test
    void parserReadsRunLabelsAndStopCargo() {
        List<MovementLeg> legs = MovementParser.parse("""
                Pickup[A] Place GBMNC to Port GBFXT Road 450 kg
                Pickup[B] GBBHM to GBCVT Road 1,200 kg
                Pickup[B] GBCVT to Port GBFXT Road 830.5 kg
                Port GBFXT to Port CNSHA Sea
                Delivery[1] CNSHA to CNSZX Road 1 TEU
                Delivery CNSHA to CNHGH Road 2 kg 0.5 TEU
                """);

        assertThat(legs).extracting(leg -> leg.kind().displayName() + " " + (leg.run() == null ? "" : leg.run()) + " "
                        + text(leg.stopKg()) + " " + text(leg.stopTeu()))
                .containsExactly(
                        "Pickup A 450 ",
                        "Pickup B 1200 ",
                        "Pickup B 830.5 ",
                        "Main   ",
                        "Delivery 1  1",
                        "Delivery  2 0.5");
        assertThat(legs.get(0).toString()).isEqualTo("Pickup[A] GBMNC to GBFXT Road");
    }

    @Test
    void parserAcceptsTeuBeforeWeightAndRejectsBadAmounts() {
        MovementLeg leg = MovementParser.parse("Delivery[1] CNSHA to CNSZX Road 1 TEU 4,000 kg").get(0);

        assertThat(leg.stopTeu()).isEqualTo(1.0);
        assertThat(leg.stopKg()).isEqualTo(4000.0);
        assertThatThrownBy(() -> MovementParser.parse("Pickup[A] GBMNC to GBFXT Road 12,00 kg"))
                .isInstanceOf(MovementFormatException.class)
                .hasMessageStartingWith("Line 1 is not a recognised leg");
        assertThatThrownBy(() -> MovementParser.parse("Pickup[A] GBMNC to GBFXT Road 450 kg 1 TEU 200 kg"))
                .isInstanceOf(MovementFormatException.class)
                .hasMessageStartingWith("Line 1 gives a stop weight twice");
        assertThatThrownBy(() -> MovementParser.parse("Pickup[A] GBMNC to GBFXT Road ٤٥٠ kg"))
                .isInstanceOf(MovementFormatException.class)
                .hasMessage("Line 1: \"٤٥٠ kg\" is not a positive amount.");
        assertThatThrownBy(() -> MovementParser.parse("Pickup[A] GBMNC to GBFXT Road 0 kg"))
                .isInstanceOf(MovementFormatException.class)
                .hasMessage("Line 1: \"0 kg\" is not a positive amount.");
    }

    @Test
    void parserRejectsAWhitespacePaddedLineQuickly() {
        String padded = "Pickup GBMNC to GBFXT Road 450" + " ".repeat(40_000) + "kg" + " ".repeat(40_000) + "x";
        // Warm the pattern and the JIT once, so the timing measures matching rather than JVM start-up.
        MovementParser.tryParseLine(padded);

        long start = System.nanoTime();
        var leg = MovementParser.tryParseLine(padded);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(leg).isEmpty();
        // The pattern must not backtrack over runs of spaces.
        assertThat(elapsedMs).isLessThan(500);
        assertThat(MovementParser.tryParseLine("Pickup[A]   GBMNC \t to  GBFXT   Road  450   kg").orElseThrow().stopKg())
                .isEqualTo(450.0);
        // Runs of whitespace inside a run label are read as one separator.
        assertThat(MovementParser.tryParseLine("Pickup[Shipper  A] GBMNC to GBFXT Road").orElseThrow().run())
                .isEqualTo("Shipper A");
    }

    @Test
    void toTextLabelsRunsAndNamesTheCriticalPath() {
        String text = calculate(consolidationPlan()).toText();

        assertThat(text).contains("Pickup[2]").contains("Delivery[1]").contains("even_split");
        assertThat(text).contains("Critical path  = legs ");
        assertThat(text).contains("CO2e per tonne × the load each leg carries");
        // A long run label widens the Kind column instead of running into Mode.
        assertThat(text).contains("Delivery[1] Road");
    }
}
