package io.github.skuirrels.traderouter.movements;

import io.github.skuirrels.traderouter.TradeRouterOptions;
import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.locations.LocationFunction;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * A multi-leg movement to be routed: an ordered list of legs plus the options and lookups needed to route
 * them. Setters return this instance for chaining.
 */
public final class MovementRequest {
    private List<MovementLeg> legs = new ArrayList<>();
    private final Map<String, Coordinate> coordinates = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private double coordinateCodeToleranceKm = 50.0;
    private LocationResolver resolver;
    private final Map<String, Set<LocationFunction>> additionalLocationFunctions = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private TradeRouterOptions seaOptions;
    private EmissionFactors emissions = EmissionFactors.glecDefaults();
    private Double cargoTonnes;
    private Double cargoTeu;
    private double portDwellHours = 24.0;
    private Double seaOperationalAllowance;
    private double transshipmentConnectionHours = 48.0;
    private double railOriginTerminalHours;
    private double railDestinationTerminalHours;
    private double railInterchangeHours;
    private final Map<Integer, Integer> railInterchangeCounts = new TreeMap<>();
    private double railBorderCrossingHours;
    private final Map<TransportMode, Double> speedsKmh = new EnumMap<>(TransportMode.class);
    private RoadRouteProvider roadRouteProvider;
    private RailRoutingMode railRoutingMode = RailRoutingMode.PREFER_NETWORK_THEN_GREAT_CIRCLE;
    private double railNetworkSnapKm = 25.0;
    private RoadRoutingMode roadRoutingMode = RoadRoutingMode.PREFER_NETWORK_THEN_ESTIMATE;
    private RoadDurationMode roadDurationMode = RoadDurationMode.CONFIGURED_SPEED;
    private RoadDistanceEstimator roadDistanceEstimator = DistanceDecayRoadDistanceEstimator.getDefault();
    private final Map<Integer, SuppliedRoute> roadRouteOverrides = new TreeMap<>();
    private final Map<Integer, SuppliedRoute> railRouteOverrides = new TreeMap<>();

    /** Creates an empty request. */
    public MovementRequest() {
        speedsKmh.put(TransportMode.ROAD, 60.0);
        speedsKmh.put(TransportMode.RAIL, 80.0);
        speedsKmh.put(TransportMode.AIR, 800.0);
    }

    /** Creates a request for the given legs. */
    public MovementRequest(List<MovementLeg> legs) {
        this();
        setLegs(legs);
    }

    /** Creates a request for a fluent plan's legs. */
    public static MovementRequest of(MovementPlan plan) {
        Objects.requireNonNull(plan, "plan");
        return new MovementRequest(plan.legs());
    }

    /** Creates a request by parsing leg lines with {@link MovementParser}. */
    public static MovementRequest of(String legsText) {
        return new MovementRequest(MovementParser.parse(legsText));
    }

    /** Ordered legs of the movement. */
    public List<MovementLeg> getLegs() {
        return legs;
    }

    /** Sets the legs. */
    public MovementRequest setLegs(List<MovementLeg> legs) {
        this.legs = legs == null ? null : new ArrayList<>(legs);
        return this;
    }

    /**
     * Coordinates for location codes, keyed case-insensitively by code. Checked before the embedded port
     * database, so an entry here overrides a port's stored position; the port record is then not attached to
     * the leg. Use this when the embedded list disagrees with your code conventions, for example CNSHG, which
     * the list holds as Sanshan rather than the Port of Shanghai. The map is live and may be modified.
     */
    public Map<String, Coordinate> getCoordinates() {
        return coordinates;
    }

    /** Adds a coordinate for a location code. */
    public MovementRequest putCoordinate(String code, Coordinate coordinate) {
        coordinates.put(code, coordinate);
        return this;
    }

    /**
     * Furthest, in kilometres, that coordinates given with a known code may lie from the code's listed position
     * before the leg carries a {@code location_warning}. The coordinates are still used. The default is 50 km, the
     * distance the resolver already allows between a port and its town. Set {@link Double#POSITIVE_INFINITY} to turn
     * the check off. Coordinates of exactly (0, 0) are always treated as a placeholder: with a code they are ignored
     * in favour of the code's position, and without one they are used as given with a {@code location_warning}.
     */
    public double getCoordinateCodeToleranceKm() {
        return coordinateCodeToleranceKm;
    }

    /** Sets the coordinate and code tolerance in kilometres. */
    public MovementRequest setCoordinateCodeToleranceKm(double coordinateCodeToleranceKm) {
        this.coordinateCodeToleranceKm = coordinateCodeToleranceKm;
        return this;
    }

    /**
     * Optional resolver consulted last, for codes that are neither in {@link #getCoordinates()} nor in the
     * embedded port database, or null.
     */
    public LocationResolver getResolver() {
        return resolver;
    }

    /** Sets the resolver. */
    public MovementRequest setResolver(LocationResolver resolver) {
        this.resolver = resolver;
        return this;
    }

    /**
     * Functions to add to a location's recorded UN/LOCODE functions, keyed case-insensitively by code. The UNECE
     * list under-records many terminals, and the embedded sea-port and rail supplements cover only reviewed codes,
     * so a leg to another rail-served place can still be rejected. Declaring {@link LocationFunction#RAIL_TERMINAL}
     * here lets the waypoint and mode checks accept it. The functions are added for validation and change how a code
     * resolves in one case only: declaring {@link LocationFunction#SEA_PORT} for a code that UN/LOCODE records as a
     * named airport keeps the port-list record under that code. The map is live and may be modified.
     */
    public Map<String, Set<LocationFunction>> getAdditionalLocationFunctions() {
        return additionalLocationFunctions;
    }

    /** Declares functions to add to a location code's recorded UN/LOCODE functions for validation. */
    public MovementRequest addLocationFunctions(String code, LocationFunction first, LocationFunction... rest) {
        // Merge into a fresh set: a caller may have stored an immutable set through the live map.
        additionalLocationFunctions.merge(code, EnumSet.of(first, rest), (existing, added) -> {
            Set<LocationFunction> merged = EnumSet.copyOf(added);
            merged.addAll(existing);
            return merged;
        });
        return this;
    }

    /**
     * Options applied to every sea leg, or null for defaults. Units and vessel speed here also govern the
     * totals. {@code appendOriginDestination} is always treated as true for movement legs so that consecutive
     * legs join end to end.
     */
    public TradeRouterOptions getSeaOptions() {
        return seaOptions;
    }

    /** Sets the sea options. */
    public MovementRequest setSeaOptions(TradeRouterOptions seaOptions) {
        this.seaOptions = seaOptions;
        return this;
    }

    /**
     * CO2e intensity per mode used for the emission figures on each leg. Defaults to the GLEC v3.3 values,
     * {@link EmissionFactors#glecDefaults()}; set {@link EmissionFactors#glecV32Defaults()} to stay comparable with a
     * v3.2 baseline.
     */
    public EmissionFactors getEmissions() {
        return emissions;
    }

    /** Sets the emission factors. */
    public MovementRequest setEmissions(EmissionFactors emissions) {
        this.emissions = emissions;
        return this;
    }

    /**
     * Cargo weight in tonnes, gross physical weight, or null. When set, each leg and the totals also report
     * absolute CO2e in kilograms; otherwise only the per-tonne figures are reported. Main carriage is charged on it.
     * A pickup or delivery run is charged on the load worked out from its stops' {@link MovementLeg#stopKg()}, and
     * stops without a weight share whatever is left of this weight equally.
     */
    public Double getCargoTonnes() {
        return cargoTonnes;
    }

    /** Sets the cargo weight. */
    public MovementRequest setCargoTonnes(Double cargoTonnes) {
        this.cargoTonnes = cargoTonnes;
        return this;
    }

    /**
     * Container count in TEU (a 40-foot box is 2, a 40-foot high cube 2.25), or null. When set, sea legs use
     * the per-TEU rate instead of the per-tonne rate, and road and rail legs are charged on the greater of
     * {@link #getCargoTonnes()} and the GLEC average of 10 t per TEU, since a light container still needs a whole
     * truck or wagon slot. Air legs use {@link #getCargoTonnes()}, or the TEU average when no weight is given.
     * The count applies to main carriage and to a single pickup or delivery; it is never shared across the stops of
     * pickup or delivery runs, which carry only the {@link MovementLeg#stopTeu()} stated on them.
     */
    public Double getCargoTeu() {
        return cargoTeu;
    }

    /** Sets the container count. */
    public MovementRequest setCargoTeu(Double cargoTeu) {
        this.cargoTeu = cargoTeu;
        return this;
    }

    /**
     * Hours spent handling cargo at each end of every sea leg. The default is 24 hours for loading or
     * discharge. A consecutive sea leg also receives {@link #getTransshipmentConnectionHours()}.
     */
    public double getPortDwellHours() {
        return portDwellHours;
    }

    /** Sets the port dwell hours. */
    public MovementRequest setPortDwellHours(double portDwellHours) {
        this.portDwellHours = portDwellHours;
        return this;
    }

    /**
     * Fraction of sea travelling time added for normal service operations that shortest-path geometry cannot
     * represent: intermediate port calls, restricted-water slowdowns, pilotage and berth approaches. Leave
     * null, the default, and each sea leg takes the fraction for its trade corridor from
     * {@link SeaServiceAllowance}, which was fitted to observed port-to-port sailings. Set a value to apply
     * one fraction to every sea leg instead; 0 gives pure distance-divided-by-speed time.
     */
    public Double getSeaOperationalAllowance() {
        return seaOperationalAllowance;
    }

    /** Sets a fixed sea operational allowance fraction, or null for the corridor table. */
    public MovementRequest setSeaOperationalAllowance(Double seaOperationalAllowance) {
        this.seaOperationalAllowance = seaOperationalAllowance;
        return this;
    }

    /**
     * Connection time added before each sea leg that immediately follows another sea leg. The default is 48
     * hours. Set to zero when consecutive sea legs represent a through service rather than a transshipment.
     */
    public double getTransshipmentConnectionHours() {
        return transshipmentConnectionHours;
    }

    /** Sets the transshipment connection hours. */
    public MovementRequest setTransshipmentConnectionHours(double transshipmentConnectionHours) {
        this.transshipmentConnectionHours = transshipmentConnectionHours;
        return this;
    }

    /**
     * Hours added to every rail leg for the wait at its origin terminal: loading or ramp dwell before the train
     * departs. The default is zero, which keeps rail time as distance divided by speed. Reported in the leg's
     * rail terminal hours together with {@link #getRailDestinationTerminalHours()}.
     */
    public double getRailOriginTerminalHours() {
        return railOriginTerminalHours;
    }

    /** Sets the rail origin terminal hours. */
    public MovementRequest setRailOriginTerminalHours(double railOriginTerminalHours) {
        this.railOriginTerminalHours = railOriginTerminalHours;
        return this;
    }

    /**
     * Hours added to every rail leg for the wait at its destination terminal: arrival, unloading or ramp dwell
     * before the cargo is available. The default is zero.
     */
    public double getRailDestinationTerminalHours() {
        return railDestinationTerminalHours;
    }

    /** Sets the rail destination terminal hours. */
    public MovementRequest setRailDestinationTerminalHours(double railDestinationTerminalHours) {
        this.railDestinationTerminalHours = railDestinationTerminalHours;
        return this;
    }

    /**
     * Hours added for each interchange between Class I railroads on a rail leg. The count comes from
     * {@link #getRailInterchangeCounts()} when set for the leg, otherwise it is estimated from the track owners
     * along a leg routed on the embedded network by {@link RailServiceAllowance#countClassIInterchanges}. The
     * estimate is approximate, because the network names track owners rather than train operators. Great-circle
     * and supplied rail legs have no routed path and receive no interchange time unless a count is set. The
     * default is zero.
     */
    public double getRailInterchangeHours() {
        return railInterchangeHours;
    }

    /** Sets the hours per rail interchange. */
    public MovementRequest setRailInterchangeHours(double railInterchangeHours) {
        this.railInterchangeHours = railInterchangeHours;
        return this;
    }

    /**
     * Interchange counts keyed by one-based rail leg sequence, used instead of the estimate from the routed path.
     * Use it when the railroads that carry the leg are known, for example 0 for a single-line Class I move. The
     * map is live and may be modified.
     */
    public Map<Integer, Integer> getRailInterchangeCounts() {
        return railInterchangeCounts;
    }

    /** Sets the interchange count for a one-based rail leg sequence. */
    public MovementRequest putRailInterchangeCount(int sequence, int count) {
        railInterchangeCounts.put(sequence, count);
        return this;
    }

    /**
     * Hours added for each crossing of the US–Canada or US–Mexico border by a rail leg, counted from the
     * UN/LOCODE country of each end by {@link RailServiceAllowance#countBorderCrossings}. A leg whose end has no
     * UN/LOCODE-shaped code receives none. The default is zero.
     */
    public double getRailBorderCrossingHours() {
        return railBorderCrossingHours;
    }

    /** Sets the hours per rail border crossing. */
    public MovementRequest setRailBorderCrossingHours(double railBorderCrossingHours) {
        this.railBorderCrossingHours = railBorderCrossingHours;
        return this;
    }

    /**
     * Assumed average speed in kilometres per hour for each non-sea mode, used to estimate leg duration.
     * Defaults: road 60, rail 80, air 800. Sea speed comes from {@link #getSeaOptions()}. The map is live and
     * may be modified.
     */
    public Map<TransportMode, Double> getSpeedsKmh() {
        return speedsKmh;
    }

    /** Sets the speed for a non-sea mode. */
    public MovementRequest setSpeedKmh(TransportMode mode, double speedKmh) {
        speedsKmh.put(mode, speedKmh);
        return this;
    }

    /**
     * Optional road-network provider, such as {@link OsrmRoadRouteProvider}, or null. It is used only by
     * {@code calculateMovementAsync}; synchronous movement calculation rejects a request that expects to call it.
     */
    public RoadRouteProvider getRoadRouteProvider() {
        return roadRouteProvider;
    }

    /** Sets the road-network provider. */
    public MovementRequest setRoadRouteProvider(RoadRouteProvider roadRouteProvider) {
        this.roadRouteProvider = roadRouteProvider;
        return this;
    }

    /**
     * Controls rail legs. By default a leg whose ends both lie near the embedded North American rail network is
     * routed on it; any other rail leg keeps great-circle distance and carries a warning.
     */
    public RailRoutingMode getRailRoutingMode() {
        return railRoutingMode;
    }

    /** Sets the rail routing mode. */
    public MovementRequest setRailRoutingMode(RailRoutingMode railRoutingMode) {
        this.railRoutingMode = railRoutingMode;
        return this;
    }

    /**
     * Furthest a rail leg's end may lie from the nearest point of the rail network, in kilometres, for the leg to
     * be routed on it. The default is 25 km, enough for a UN/LOCODE city position to reach a line through its
     * city. The gap at each end is added to the leg as straight-line distance.
     */
    public double getRailNetworkSnapKm() {
        return railNetworkSnapKm;
    }

    /** Sets the rail network snap distance in kilometres. */
    public MovementRequest setRailNetworkSnapKm(double railNetworkSnapKm) {
        this.railNetworkSnapKm = railNetworkSnapKm;
        return this;
    }

    /** Controls provider use and fallback behaviour for road legs. */
    public RoadRoutingMode getRoadRoutingMode() {
        return roadRoutingMode;
    }

    /** Sets the road routing mode. */
    public MovementRequest setRoadRoutingMode(RoadRoutingMode roadRoutingMode) {
        this.roadRoutingMode = roadRoutingMode;
        return this;
    }

    /**
     * Controls road travelling-time calculation. The default uses routed or estimated distance divided by the
     * road entry of {@link #getSpeedsKmh()}. Set {@link RoadDurationMode#ROUTE_DURATION_WHEN_AVAILABLE} to
     * prefer a duration returned by a route provider or authoritative imported route.
     */
    public RoadDurationMode getRoadDurationMode() {
        return roadDurationMode;
    }

    /** Sets the road duration mode. */
    public MovementRequest setRoadDurationMode(RoadDurationMode roadDurationMode) {
        this.roadDurationMode = roadDurationMode;
        return this;
    }

    /**
     * Deterministic fallback used when a road-network route is not configured or lies outside its coverage.
     * Defaults to a calibrated distance-decay circuity model. Set a different implementation to override it.
     */
    public RoadDistanceEstimator getRoadDistanceEstimator() {
        return roadDistanceEstimator;
    }

    /** Sets the fallback road-distance estimator. */
    public MovementRequest setRoadDistanceEstimator(RoadDistanceEstimator roadDistanceEstimator) {
        this.roadDistanceEstimator = roadDistanceEstimator;
        return this;
    }

    /**
     * Complete road results imported from an authoritative upstream routing system, keyed by one-based leg
     * sequence. These take precedence over both a configured provider and the fallback estimator. Do not use
     * fixed literals here to force an expected result; application and sample code should use the estimator or
     * a configured provider. The map is live and may be modified.
     */
    public Map<Integer, SuppliedRoute> getRoadRouteOverrides() {
        return roadRouteOverrides;
    }

    /** Adds an imported road result for a one-based leg sequence. */
    public MovementRequest putRoadRouteOverride(int sequence, SuppliedRoute route) {
        roadRouteOverrides.put(sequence, route);
        return this;
    }

    /**
     * Complete rail results imported from an authoritative upstream routing system, keyed by one-based leg
     * sequence. An entry takes precedence over the embedded rail network and great-circle distance, so use it where
     * the network has no coverage or a rail planner knows the actual route. A supplied duration is used as given;
     * otherwise duration is the supplied distance divided by the configured rail speed. The map is live and may be
     * modified.
     */
    public Map<Integer, SuppliedRoute> getRailRouteOverrides() {
        return railRouteOverrides;
    }

    /** Adds an imported rail result for a one-based leg sequence. */
    public MovementRequest putRailRouteOverride(int sequence, SuppliedRoute route) {
        railRouteOverrides.put(sequence, route);
        return this;
    }
}
