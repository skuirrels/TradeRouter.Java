package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.common.DistanceUnit;
import io.github.skuirrels.traderouter.common.Haversine;
import io.github.skuirrels.traderouter.common.RouteNormalizer;
import io.github.skuirrels.traderouter.data.EmbeddedResources;
import io.github.skuirrels.traderouter.geojson.GeoJsonFeature;
import io.github.skuirrels.traderouter.geojson.GeoJsonGeometry;
import io.github.skuirrels.traderouter.geojson.TradeRouterProperties;
import io.github.skuirrels.traderouter.graph.MaritimeGraph;
import io.github.skuirrels.traderouter.graph.PathResult;
import io.github.skuirrels.traderouter.locations.AirportDatabase;
import io.github.skuirrels.traderouter.locations.RailHubDatabase;
import io.github.skuirrels.traderouter.locations.LocationFunction;
import io.github.skuirrels.traderouter.locations.UnLocode;
import io.github.skuirrels.traderouter.locations.UnLocodeDatabase;
import io.github.skuirrels.traderouter.movements.CorridorAllowance;
import io.github.skuirrels.traderouter.movements.EmissionFactors;
import io.github.skuirrels.traderouter.movements.LegResult;
import io.github.skuirrels.traderouter.movements.Location;
import io.github.skuirrels.traderouter.movements.LocationResolver;
import io.github.skuirrels.traderouter.movements.MovementLeg;
import io.github.skuirrels.traderouter.movements.MovementRequest;
import io.github.skuirrels.traderouter.movements.MovementResult;
import io.github.skuirrels.traderouter.movements.RailServiceAllowance;
import io.github.skuirrels.traderouter.movements.ResolvedLocation;
import io.github.skuirrels.traderouter.movements.RoadRoutingMode;
import io.github.skuirrels.traderouter.movements.SeaServiceAllowance;
import io.github.skuirrels.traderouter.movements.TransportMode;
import io.github.skuirrels.traderouter.movements.WaypointKind;
import io.github.skuirrels.traderouter.passages.Passage;
import io.github.skuirrels.traderouter.ports.Port;
import io.github.skuirrels.traderouter.ports.PortDatabase;
import io.github.skuirrels.traderouter.ports.PortPair;
import io.github.skuirrels.traderouter.ports.PortParameters;
import io.github.skuirrels.traderouter.seaareas.SeaArea;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Default implementation of the {@link TradeRouterEngine} maritime navigation engine. Thread-safe and designed
 * for high-concurrency routing.
 */
public final class DefaultTradeRouterEngine implements TradeRouterEngine {
    private static final class DefaultHolder {
        static final DefaultTradeRouterEngine INSTANCE = new DefaultTradeRouterEngine();
    }

    private static final Set<LocationFunction> SEA_PORT_ONLY = LocationFunction.of(LocationFunction.SEA_PORT);
    private static final Set<LocationFunction> AIRPORT_ONLY = LocationFunction.of(LocationFunction.AIRPORT);
    private static final Set<LocationFunction> RAIL_TERMINAL_ONLY = LocationFunction.of(LocationFunction.RAIL_TERMINAL);
    private static final Set<LocationFunction> RAIL_SERVED = LocationFunction.of(
            LocationFunction.RAIL_TERMINAL, LocationFunction.MULTIMODAL);
    private static final String ADDITIONAL_FUNCTIONS_HINT =
            "If the UN/LOCODE record is incomplete, declare the function in MovementRequest.getAdditionalLocationFunctions().";
    private static final Set<LocationFunction> TERMINAL_FUNCTIONS = LocationFunction.of(
            LocationFunction.SEA_PORT, LocationFunction.RAIL_TERMINAL, LocationFunction.ROAD_TERMINAL, LocationFunction.MULTIMODAL);
    private static final Set<LocationFunction> DEPOT_FUNCTIONS = LocationFunction.of(
            LocationFunction.ROAD_TERMINAL, LocationFunction.RAIL_TERMINAL, LocationFunction.MULTIMODAL);

    private final Lazy<MaritimeGraph> lazyGraph;
    private final Lazy<PortDatabase> lazyPorts;
    private final String maritimeDistanceSource;
    private final Lazy<UnLocodeDatabase> lazyUnLocodes = new Lazy<>(EmbeddedResources::loadUnLocodes);
    private final Lazy<AirportDatabase> lazyAirports = new Lazy<>(() -> AirportDatabase.fromUnLocodes(unLocodes()));
    private final Lazy<Map<String, String>> lazyPortCodeAliases = new Lazy<>(EmbeddedResources::loadPortCodeAliases);
    private final Lazy<MaritimeGraph> lazyRailGraph = new Lazy<>(EmbeddedResources::loadRailGraph);
    private final Lazy<RailHubDatabase> lazyRailHubs = new Lazy<>(EmbeddedResources::loadRailHubs);

    /** The default global instance with the embedded Marnet and ports datasets, created lazily on first use. */
    public static DefaultTradeRouterEngine getDefault() {
        return DefaultHolder.INSTANCE;
    }

    /** Creates an engine using the default embedded datasets, loaded lazily on first use. */
    public DefaultTradeRouterEngine() {
        this(EmbeddedResources::loadMaritimeGraph, EmbeddedResources::loadPortDatabase, "marnet");
    }

    /** Creates an engine with custom graph and port instances. The graph must be finalized with buildIndex(). */
    public DefaultTradeRouterEngine(MaritimeGraph graph, PortDatabase ports) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(ports, "ports");
        if (!graph.isReadOnly()) {
            throw new IllegalArgumentException(
                    "The custom graph must be finalized with buildIndex() before it is used by an engine.");
        }
        lazyGraph = Lazy.of(graph);
        lazyPorts = Lazy.of(ports);
        maritimeDistanceSource = "custom_graph";
    }

    /** Creates an engine with custom factories, invoked lazily on first use. */
    public DefaultTradeRouterEngine(Supplier<MaritimeGraph> graphFactory, Supplier<PortDatabase> portsFactory) {
        this(graphFactory, portsFactory, "custom_graph");
    }

    private DefaultTradeRouterEngine(
            Supplier<MaritimeGraph> graphFactory,
            Supplier<PortDatabase> portsFactory,
            String maritimeDistanceSource) {
        Objects.requireNonNull(graphFactory, "graphFactory");
        Objects.requireNonNull(portsFactory, "portsFactory");
        lazyGraph = new Lazy<>(() -> validateGraph(graphFactory.get()));
        lazyPorts = new Lazy<>(() -> {
            PortDatabase ports = portsFactory.get();
            if (ports == null) {
                throw new IllegalStateException("The port factory returned null.");
            }
            return ports;
        });
        this.maritimeDistanceSource = maritimeDistanceSource;
    }

    @Override
    public MaritimeGraph graph() {
        return lazyGraph.get();
    }

    @Override
    public PortDatabase ports() {
        return lazyPorts.get();
    }

    /** The embedded UN/LOCODE list, used to resolve movement locations that are not sea ports. */
    public UnLocodeDatabase unLocodes() {
        return lazyUnLocodes.get();
    }

    /**
     * The airports: the embedded UN/LOCODEs with the airport function and a coordinate, indexed as {@link #ports()}
     * indexes the sea ports.
     */
    public AirportDatabase airports() {
        return lazyAirports.get();
    }

    /**
     * The freight rail hubs: the United States' rail TOFC/COFC terminals in the BTS National Transportation Atlas
     * Database, each with the UN/LOCODE of the city it serves, indexed as {@link #ports()} indexes the sea ports.
     */
    public RailHubDatabase railHubs() {
        return lazyRailHubs.get();
    }

    /**
     * The embedded North American rail graph, the main line of the BTS North American Rail Network, used to route
     * rail legs. Edge labels are the reporting marks of the railroads owning the track.
     */
    public MaritimeGraph railGraph() {
        return lazyRailGraph.get();
    }

    @Override
    public GeoJsonFeature calculateRoute(Coordinate origin, Coordinate destination, TradeRouterOptions options) {
        return calculateRoutes(origin, destination, options).get(0);
    }

    @Override
    public GeoJsonFeature calculateRoute(double originLon, double originLat, double destLon, double destLat, TradeRouterOptions options) {
        return calculateRoute(new Coordinate(originLon, originLat), new Coordinate(destLon, destLat), options);
    }

    @Override
    public GeoJsonFeature calculateRoute(String originPortCode, String destPortCode, TradeRouterOptions options) {
        Port originPort = getPortByCodeOrAlias(originPortCode);
        if (originPort == null) {
            throw new IllegalArgumentException("Port '" + originPortCode + "' not found in port database.");
        }
        Port destPort = getPortByCodeOrAlias(destPortCode);
        if (destPort == null) {
            throw new IllegalArgumentException("Port '" + destPortCode + "' not found in port database.");
        }

        GeoJsonFeature feature = calculateRoute(originPort.coordinate(), destPort.coordinate(), options);
        feature.properties().setPortOrigin(originPort);
        feature.properties().setPortDest(destPort);
        return feature;
    }

    /**
     * Finds a port by its code. A code the port list does not hold is looked up in the reviewed alias list, which
     * maps official UN/LOCODEs such as AGSJO to the port list's own code for the same port, here AGSJS.
     */
    private Port getPortByCodeOrAlias(String portCode) {
        if (portCode == null || portCode.isBlank()) {
            throw new IllegalArgumentException("Port code cannot be null or whitespace.");
        }
        String code = portCode.trim().toUpperCase(Locale.ROOT);
        // UN/LOCODE is looked up only for duplicated codes, so a port-to-port route does not load the list.
        Port port = selectPortRecord(code, () -> unLocodes().getByCode(code));
        if (port != null) {
            return port;
        }
        String alias = lazyPortCodeAliases.get().get(code);
        return alias != null ? selectPortRecord(alias, () -> unLocodes().getByCode(alias)) : null;
    }

    /**
     * Picks the port-list record for a code. Some codes have more than one record: the one nearest the code's
     * UN/LOCODE position is taken, or, when UN/LOCODE has no position, the first terminal record of a group lying
     * within {@link #PORT_LIST_NAMESAKE_KM}, since that is one port listed twice, as Nhava Sheva and Jawaharlal
     * Nehru Port are under INNSA.
     *
     * @param code     the upper-case code
     * @param unLocode supplies the code's UN/LOCODE record, or null when it has none; called only for duplicated codes
     */
    private Port selectPortRecord(String code, Supplier<UnLocode> unLocode) {
        List<Port> candidates = ports().getByCodeCandidates(code);
        if (candidates.size() <= 1) {
            return candidates.isEmpty() ? null : candidates.get(0);
        }
        UnLocode listed = unLocode.get();
        if (listed != null && listed.coordinate() != null) {
            return ports().getByCode(code, listed.coordinate());
        }

        double spread = 0.0;
        for (Port a : candidates) {
            for (Port b : candidates) {
                spread = Math.max(spread, Haversine.distanceKm(a.coordinate(), b.coordinate()));
            }
        }
        if (spread > PORT_LIST_NAMESAKE_KM) {
            throw new IllegalArgumentException(String.format(Locale.ROOT,
                    "Port code '%s' has %d port-list records up to %s km apart, and UN/LOCODE publishes no position "
                            + "to choose between them. Supply the location as a coordinate.",
                    code, candidates.size(), n0(spread)));
        }
        for (Port candidate : candidates) {
            if (candidate.isTerminal()) {
                return candidate;
            }
        }
        return candidates.get(0);
    }

    @Override
    public List<GeoJsonFeature> calculateRoutes(Coordinate origin, Coordinate destination, TradeRouterOptions options) {
        List<SeaRoute> routes = seaRoutes(origin, destination, options);
        List<GeoJsonFeature> features = new ArrayList<>(routes.size());
        for (SeaRoute route : routes) {
            features.add(route.feature());
        }
        return features;
    }

    /**
     * A sea route with how far each requested end lies from the network node the route starts or ends at, which
     * a movement sea leg needs to name its own ends in the network-access warning. .NET keeps these as internal
     * properties of the feature; Java keeps them off the public API.
     */
    private record SeaRoute(GeoJsonFeature feature, double originAccessKm, double destinationAccessKm, boolean singleNode) {
    }

    private List<SeaRoute> seaRoutes(Coordinate origin, Coordinate destination, TradeRouterOptions options) {
        Objects.requireNonNull(origin, "origin").validate();
        Objects.requireNonNull(destination, "destination").validate();

        TradeRouterOptions effective = (options == null ? new TradeRouterOptions() : options).copy();
        effective.validate();
        DistanceUnit units = effective.getUnits();
        double speedKnots = effective.getSpeedKnots();
        boolean appendOrigDest = effective.isAppendOriginDestination();
        boolean includePorts = effective.isIncludePorts();
        boolean returnPassages = effective.isReturnPassages();
        boolean returnSeaAreas = effective.isReturnSeaAreas();
        Set<String> restrictions = effective.getClosedPassages();
        String algorithm = effective.getAlgorithm();

        List<PortPair> portMatrix;
        if (includePorts) {
            List<PortPair> matrix = ports().getSelectedPortMatrix(origin, destination, effective.getPortParameters());
            portMatrix = matrix.isEmpty() ? List.of(new PortPair(null, null)) : matrix;
        } else {
            portMatrix = List.of(new PortPair(null, null));
        }

        List<SeaRoute> results = new ArrayList<>(portMatrix.size());

        for (PortPair pair : portMatrix) {
            Port pFrom = pair.originPort();
            Port pTo = pair.destPort();
            Coordinate routedOrigin = pFrom != null ? pFrom.coordinate() : origin;
            Coordinate routedDest = pTo != null ? pTo.coordinate() : destination;

            PathResult shortest = graph().shortestPath(routedOrigin, routedDest, restrictions, algorithm);

            // How far each requested end lies from the network node the route starts or ends at. Measured before the
            // endpoints below are inserted into the path, which the route coordinates take over.
            boolean routed = shortest.found();
            double originAccessKm = routed ? Haversine.distanceKm(origin, shortest.path().get(0)) : 0.0;
            double destinationAccessKm = routed
                    ? Haversine.distanceKm(destination, shortest.path().get(shortest.path().size() - 1))
                    : 0.0;
            boolean singleNode = routed && shortest.path().size() == 1;

            List<Coordinate> routeCoords;
            if (!shortest.found()) {
                routeCoords = new ArrayList<>();
            } else {
                // A one-node path means both endpoints snap to the same network node. Emit a straight line
                // between the routed endpoints so the LineString always has two positions and a real length.
                if (shortest.path().size() == 1) {
                    routeCoords = new ArrayList<>(2);
                    routeCoords.add(routedOrigin);
                    routeCoords.add(routedDest);
                } else {
                    routeCoords = shortest.path(); // freshly allocated per query, safe to take ownership
                }

                if (includePorts && !routeCoords.isEmpty()) {
                    if (!routeCoords.get(0).equals(routedOrigin)) {
                        routeCoords.add(0, routedOrigin);
                    }
                    if (!routeCoords.get(routeCoords.size() - 1).equals(routedDest)) {
                        routeCoords.add(routedDest);
                    }
                }

                if (appendOrigDest && !routeCoords.isEmpty()) {
                    if (!routeCoords.get(0).equals(origin)) {
                        routeCoords.add(0, origin);
                    }
                    if (!routeCoords.get(routeCoords.size() - 1).equals(destination)) {
                        routeCoords.add(destination);
                    }
                }
            }

            RouteNormalizer.ProcessedRoute processed = RouteNormalizer.processRoute(routeCoords, graph(), returnPassages);
            List<Coordinate> normalizedCoords = processed.lineString();

            double totalLength = normalizedCoords.size() > 1
                    ? Haversine.calculatePathLength(normalizedCoords, units)
                    : 0.0;
            double duration = totalLength > 0 ? Haversine.calculateDurationHours(speedKnots, totalLength, units) : 0.0;

            TradeRouterProperties properties = new TradeRouterProperties()
                    .setLength(totalLength)
                    .setUnits(units.unitString())
                    .setDurationHours(duration)
                    .setDistanceBasis("maritime_network")
                    .setDistanceSource(maritimeDistanceSource)
                    .setDistanceWarning(describeNetworkAccess(null, originAccessKm, null, destinationAccessKm,
                            effective.getNetworkAccessWarningKm(), singleNode, appendOrigDest))
                    .setDurationBasis("assumed_speed")
                    .setGeometryBasis("maritime_network")
                    .setPortOrigin(includePorts ? pFrom : null)
                    .setPortDest(includePorts ? pTo : null)
                    .setTraversedPassages(returnPassages ? Passage.filterValidPassages(processed.traversedPassages()) : null)
                    // Measured on the continuous path, connectors included, before the antimeridian split.
                    .setTraversedSeaAreas(returnSeaAreas ? SeaArea.traverse(normalizedCoords) : null);

            results.add(new SeaRoute(new GeoJsonFeature(GeoJsonGeometry.fromCoordinates(normalizedCoords), properties),
                    originAccessKm, destinationAccessKm, singleNode));
        }

        return results;
    }

    @Override
    public MovementResult calculateMovement(MovementRequest request) {
        Objects.requireNonNull(request, "request");
        validateMovement(request);
        boolean hasRoadLegWithoutOverride = false;
        List<MovementLeg> legs = request.getLegs();
        for (int i = 0; i < legs.size(); i++) {
            if (legs.get(i).mode() == TransportMode.ROAD && !request.getRoadRouteOverrides().containsKey(i + 1)) {
                hasRoadLegWithoutOverride = true;
                break;
            }
        }
        if (request.getRoadRouteProvider() != null
                && request.getRoadRoutingMode() != RoadRoutingMode.ESTIMATE_ONLY
                && hasRoadLegWithoutOverride) {
            throw new IllegalStateException(
                    "This movement is configured to call a road-route provider. Use calculateMovementAsync so provider I/O does not block the calling thread.");
        }

        // Without a provider every step completes on this thread, so the future is already done.
        CompletableFuture<MovementResult> result = calculateMovementCore(request, false);
        try {
            return result.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }

    @Override
    public CompletableFuture<MovementResult> calculateMovementAsync(MovementRequest request) {
        Objects.requireNonNull(request, "request");
        validateMovement(request);
        return calculateMovementCore(request, true);
    }

    /**
     * Routes the legs one after another. Each road leg may wait on the configured provider; the next leg starts
     * when it completes. Cancelling the returned future stops further legs and cancels an in-flight provider call.
     */
    private CompletableFuture<MovementResult> calculateMovementCore(MovementRequest request, boolean allowProvider) {
        // Movement legs always include their resolved endpoints so consecutive legs join end to end.
        TradeRouterOptions seaOptions = (request.getSeaOptions() == null ? new TradeRouterOptions() : request.getSeaOptions()).copy();
        seaOptions.setAppendOriginDestination(true);
        DistanceUnit units = seaOptions.getUnits();

        Map<ResolutionKey, Resolution> resolvedByCode = new HashMap<>();
        Set<String> seaPortCodes = codesUsedOnlyAsSeaPorts(request);
        List<MovementLeg> legs = request.getLegs();
        List<LegResult> legResults = new ArrayList<>(legs.size());
        MovementTopology topology;
        MovementCargo.LegCargo[] legCargo;
        try {
            topology = MovementTopology.build(legs);
            legCargo = MovementCargo.resolve(request, topology);

            // Runs that do not meet are rejected before any leg is routed, so no road-route provider is called for
            // them. A single chain keeps checking leg by leg, as it always has, so its errors arrive in the same order.
            if (!topology.isChain()) {
                checkRunsJoin(request, topology, resolvedByCode, seaPortCodes);
            }
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }

        CompletableFuture<MovementResult> result = new CompletableFuture<>();
        AtomicReference<CompletableFuture<?>> inFlight = new AtomicReference<>();
        result.whenComplete((ignored, error) -> {
            CompletableFuture<?> pending = inFlight.get();
            if (result.isCancelled() && pending != null) {
                pending.cancel(true);
            }
        });

        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (int i = 0; i < legs.size(); i++) {
            int index = i;
            chain = chain.thenCompose(ignored -> {
                if (result.isDone()) {
                    throw new CancellationException("The movement calculation was cancelled.");
                }
                return calculateLeg(index, request, allowProvider, seaOptions, units, resolvedByCode, seaPortCodes,
                        topology, legCargo, legResults, inFlight);
            });
        }

        chain.whenComplete((ignored, error) -> {
            if (error != null) {
                result.completeExceptionally(error instanceof CompletionException && error.getCause() != null ? error.getCause() : error);
            } else {
                result.complete(new MovementResult(legResults, units.unitString(), request.getCargoTonnes(), request.getCargoTeu()));
            }
        });
        return result;
    }

    private CompletableFuture<Void> calculateLeg(
            int index,
            MovementRequest request,
            boolean allowProvider,
            TradeRouterOptions seaOptions,
            DistanceUnit units,
            Map<ResolutionKey, Resolution> resolvedByCode,
            Set<String> seaPortCodes,
            MovementTopology topology,
            MovementCargo.LegCargo[] legCargo,
            List<LegResult> legResults,
            AtomicReference<CompletableFuture<?>> inFlight) {
        List<MovementLeg> legs = request.getLegs();
        MovementLeg leg = legs.get(index);
        int sequence = index + 1;
        Resolution fromResolution = resolveLocation(leg.from(), request, resolvedByCode, seaPortCodes);
        Resolution toResolution = resolveLocation(leg.to(), request, resolvedByCode, seaPortCodes);
        ResolvedLocation from = fromResolution.resolved();
        ResolvedLocation to = toResolution.resolved();
        String fromWarning = fromResolution.warning();
        String toWarning = toResolution.warning();
        validateWaypoint(sequence, "from", leg.fromKind(), leg.mode(), from, request.getAdditionalLocationFunctions());
        validateWaypoint(sequence, "to", leg.toKind(), leg.mode(), to, request.getAdditionalLocationFunctions());

        for (int prior : topology.predecessors().get(index)) {
            checkJoin(topology, topology.isChain(), prior, legResults.get(prior).to(), index, from);
        }

        CompletableFuture<GeoJsonFeature> featureFuture;
        if (leg.mode() == TransportMode.SEA) {
            GeoJsonFeature feature = calculateSeaLeg(sequence, leg, from, to, seaOptions);
            feature.properties()
                    .setDistanceBasis("maritime_network")
                    .setDistanceSource(maritimeDistanceSource)
                    .setGeometryBasis("maritime_network")
                    .setDurationBasis("assumed_speed");
            featureFuture = CompletableFuture.completedFuture(feature);
        } else if (leg.mode() == TransportMode.ROAD) {
            featureFuture = RoadLegs.calculate(sequence, from, to, units, request, allowProvider, inFlight);
        } else if (leg.mode() == TransportMode.RAIL) {
            featureFuture = CompletableFuture.completedFuture(
                    RailLegs.calculate(sequence, from, to, units, request, this::railGraph));
        } else {
            featureFuture = CompletableFuture.completedFuture(
                    calculateStraightLeg(from, to, leg.mode(), units, request.getSpeedsKmh()));
        }

        return featureFuture.thenAccept(feature -> {
            TradeRouterProperties properties = feature.properties();
            properties.setLeg(sequence);
            properties.setMode(leg.mode().wireString());
            properties.setKind(leg.kind().wireString());
            properties.setFrom(from.label());
            properties.setTo(to.label());
            properties.setLocationWarning(Objects.equals(fromWarning, toWarning) ? fromWarning : join(fromWarning, toWarning));
            boolean isSea = leg.mode() == TransportMode.SEA;
            boolean followsSeaLeg = isSea && topology.predecessors().get(index).stream()
                    .anyMatch(prior -> legs.get(prior).mode() == TransportMode.SEA);
            properties.setPortHours(isSea ? 2.0 * request.getPortDwellHours() : 0.0);
            if (isSea) {
                CorridorAllowance allowance = request.getSeaOperationalAllowance() != null
                        ? new CorridorAllowance(SeaServiceAllowance.OVERRIDE_CORRIDOR, request.getSeaOperationalAllowance())
                        : SeaServiceAllowance.resolve(properties.getTraversedPassages(), from.coordinate(), to.coordinate());
                properties.setOperationalAllowanceFraction(allowance.fraction());
                properties.setOperationalAllowanceCorridor(allowance.corridor());
                properties.setOperationalAllowanceHours(properties.getDurationHours() * allowance.fraction());
                if (!seaOptions.isReturnPassages()) {
                    properties.setTraversedPassages(null);
                }
            } else {
                properties.setOperationalAllowanceHours(0.0);
            }
            properties.setConnectionHours(followsSeaLeg ? request.getTransshipmentConnectionHours() : 0.0);
            double railAllowanceHours = 0.0;
            if (leg.mode() == TransportMode.RAIL) {
                int crossings = RailServiceAllowance.countBorderCrossings(RailLegs.countryOf(from), RailLegs.countryOf(to));
                Integer interchanges = request.getRailInterchangeCounts().get(sequence);
                if (interchanges != null) {
                    properties.setRailInterchanges(interchanges);
                }
                int interchangeCount = properties.getRailInterchanges() != null ? properties.getRailInterchanges() : 0;
                properties.setRailTerminalHours(request.getRailOriginTerminalHours() + request.getRailDestinationTerminalHours());
                properties.setRailInterchangeHours(interchangeCount * request.getRailInterchangeHours());
                properties.setBorderCrossings(crossings);
                properties.setBorderHours(crossings * request.getRailBorderCrossingHours());
                railAllowanceHours = properties.getRailTerminalHours()
                        + properties.getRailInterchangeHours()
                        + properties.getBorderHours();
            }
            properties.setTransitHours(properties.getDurationHours()
                    + properties.getPortHours()
                    + properties.getOperationalAllowanceHours()
                    + properties.getConnectionHours()
                    + railAllowanceHours);
            boolean northAmericanRail = leg.mode() == TransportMode.RAIL
                    && RailLegs.isNorthAmerican(from, to, request, railGraph());
            MovementCargo.LegCargo cargo = legCargo[index];
            // Movement cargo is passed as stated, so a chain's figures are unchanged to the last digit.
            Double cargoTonnes = cargo.fromMovement() ? request.getCargoTonnes() : cargo.kg() == null ? null : cargo.kg() / 1000.0;
            applyEmissions(feature, leg, units, request.getEmissions(), cargoTonnes, cargo.teu(), northAmericanRail);
            if (cargo.evenSplit() && properties.getCo2eKg() != null) {
                properties.setCo2eBasis("even_split");
            }
            properties.setRun(leg.run());
            if (!cargo.fromMovement()) {
                properties.setCargoKg(cargo.kg());
                properties.setCargoTeu(cargo.teu());
            }

            legResults.add(new LegResult(sequence, leg, from, to, feature, cargo.kg(), cargo.teu()));
        });
    }

    /**
     * Resolves every leg's ends and checks that each leg starts where the legs before it end, that pickup runs with
     * no main carriage or delivery after them all end at one place, and that delivery runs with nothing before them
     * all start at one place. Nothing is routed, so a mismatch is reported before any provider is called.
     */
    private void checkRunsJoin(
            MovementRequest request,
            MovementTopology topology,
            Map<ResolutionKey, Resolution> resolvedByCode,
            Set<String> seaPortCodes) {
        List<MovementLeg> legs = request.getLegs();
        ResolvedLocation[] from = new ResolvedLocation[legs.size()];
        ResolvedLocation[] to = new ResolvedLocation[legs.size()];
        for (int i = 0; i < legs.size(); i++) {
            from[i] = resolveLocation(legs.get(i).from(), request, resolvedByCode, seaPortCodes).resolved();
            to[i] = resolveLocation(legs.get(i).to(), request, resolvedByCode, seaPortCodes).resolved();
        }

        for (int i = 0; i < legs.size(); i++) {
            for (int prior : topology.predecessors().get(i)) {
                checkJoin(topology, false, prior, to[prior], i, from[i]);
            }
        }

        if (topology.mainLegs().isEmpty() && topology.deliveryRuns().isEmpty()) {
            checkSamePlace(topology.pickupRuns().stream().map(MovementTopology.Run::lastLeg).toList(), to, "ends",
                    "Every pickup run must end at the same place.");
        }
        if (topology.mainLegs().isEmpty() && topology.pickupRuns().isEmpty()) {
            checkSamePlace(topology.deliveryRuns().stream().map(run -> run.legs().get(0)).toList(), from, "starts",
                    "Every delivery run must start at the same place.");
        }
    }

    private static void checkSamePlace(List<Integer> legs, ResolvedLocation[] places, String verb, String rule) {
        for (int j = 1; j < legs.size(); j++) {
            ResolvedLocation first = places[legs.get(0)];
            ResolvedLocation other = places[legs.get(j)];
            if (Haversine.distanceKm(first.coordinate(), other.coordinate()) > SAME_PLACE_KM) {
                throw new IllegalArgumentException(
                        "Leg " + (legs.get(j) + 1) + " " + verb + " at " + other.label() + ", but leg " + (legs.get(0) + 1)
                                + " " + verb + " at " + first.label() + ". " + rule);
            }
        }
    }

    /** Throws when leg {@code index} does not start where leg {@code prior} ends. */
    private static void checkJoin(
            MovementTopology topology,
            boolean isChain,
            int prior,
            ResolvedLocation priorEnd,
            int index,
            ResolvedLocation start) {
        if (Haversine.distanceKm(priorEnd.coordinate(), start.coordinate()) <= SAME_PLACE_KM) {
            return;
        }

        throw new IllegalArgumentException(
                "Leg " + (index + 1) + " starts at " + start.label() + ", but leg " + (prior + 1) + " ends at "
                        + priorEnd.label() + ". "
                        + (isChain || topology.runOf().get(prior) == topology.runOf().get(index)
                                ? "Movement legs must form one continuous chain."
                                : "Every pickup run must end, and every delivery run start, where main carriage meets them."));
    }

    /**
     * Stamps the leg with its GLEC-style CO2e figures: intensity in g per tonne-km, kg per tonne of cargo for
     * the leg, and absolute kg when the leg has a cargo weight or TEU count. Length is converted to kilometres first.
     */
    private static void applyEmissions(
            GeoJsonFeature feature,
            MovementLeg leg,
            DistanceUnit units,
            EmissionFactors factors,
            Double cargoTonnes,
            Double cargoTeu,
            boolean northAmericanRail) {
        TransportMode mode = leg.mode();
        TradeRouterProperties properties = feature.properties();
        double lengthKm = properties.getLength() / (units.conversionFactorFromMeters() * 1000.0);
        double gramsPerTonneKm = northAmericanRail
                ? factors.getRailNorthAmericaGramsPerTonneKm()
                : factors.gramsPerTonneKm(mode, lengthKm, leg.airService());
        if (mode == TransportMode.AIR) {
            properties.setAirService(leg.airService().wireString());
        }
        double kgPerTonne = gramsPerTonneKm * lengthKm / 1000.0;

        properties.setCo2eGramsPerTonneKm(gramsPerTonneKm);
        properties.setCo2eKgPerTonne(kgPerTonne);

        if (mode == TransportMode.SEA && cargoTeu != null) {
            // Sea legs are charged per container when a TEU count is known: a light box still moves a whole slot.
            properties.setCo2eGramsPerTeuKm(factors.getSeaGramsPerTeuKm());
            properties.setCo2eKg(factors.getSeaGramsPerTeuKm() * cargoTeu * lengthKm / 1000.0);
            properties.setCo2eBasis("teu");
            return;
        }

        // Road and rail legs of a containerised movement are charged per container too: a light box still needs a
        // whole truck or wagon slot, and the per-tonne default factors assume an average load, so these legs are
        // charged on at least the GLEC average weight per TEU. The stated weight is used only when it exceeds that.
        // Air is not containerised in TEU terms and keeps the stated weight.
        Double containerTonnes = cargoTeu != null && (mode == TransportMode.ROAD || mode == TransportMode.RAIL)
                ? cargoTeu * factors.getAverageTonnesPerTeu()
                : null;

        if (cargoTonnes != null && !(containerTonnes != null && containerTonnes > cargoTonnes)) {
            properties.setCo2eKg(kgPerTonne * cargoTonnes);
            properties.setCo2eBasis("tonnes");
        } else if (cargoTeu != null) {
            properties.setCo2eKg(kgPerTonne * cargoTeu * factors.getAverageTonnesPerTeu());
            properties.setCo2eBasis("teu_average_weight");
        }

        // A road or rail leg with a TEU count also states its rate per container: the per-tonne rate times the tonnes
        // charged per TEU. Then co2e_kg = co2e_g_per_teu_km × TEU × km / 1000 on every containerised leg, as at sea.
        if (containerTonnes != null) {
            double chargedTonnes = Math.max(containerTonnes, cargoTonnes != null ? cargoTonnes : 0.0);
            properties.setCo2eGramsPerTeuKm(gramsPerTonneKm * chargedTonnes / cargoTeu);
        }
    }

    private GeoJsonFeature calculateSeaLeg(int sequence, MovementLeg leg, ResolvedLocation from, ResolvedLocation to, TradeRouterOptions options) {
        // Passages are always collected for a movement leg: the corridor allowance is chosen from them.
        // calculateMovement drops them again when the caller did not ask for returnPassages.
        TradeRouterOptions routingOptions = options.isReturnPassages() ? options : options.copy();
        routingOptions.setReturnPassages(true);
        SeaRoute route = seaRoutes(from.coordinate(), to.coordinate(), routingOptions).get(0);
        GeoJsonFeature feature = route.feature();

        if (feature.geometry() == null || feature.geometry().positions().size() < 2) {
            throw new IllegalStateException(
                    "Leg " + sequence + " (" + leg + ") has no sea route between " + from.label() + " and " + to.label()
                            + " under the current passage restrictions.");
        }

        if (feature.properties().getPortOrigin() == null) {
            feature.properties().setPortOrigin(from.port());
        }
        if (feature.properties().getPortDest() == null) {
            feature.properties().setPortDest(to.port());
        }
        // Name the leg's own ends in the warning rather than "the origin" and "the destination".
        feature.properties().setDistanceWarning(describeNetworkAccess(from.label(), route.originAccessKm(),
                to.label(), route.destinationAccessKm(), routingOptions.getNetworkAccessWarningKm(),
                route.singleNode(), true));
        return feature;
    }

    /**
     * Describes each end of a sea route that lies further than {@code limitKm} from the network node the route
     * starts or ends at, or returns null when neither does. A null label stands for "the origin" or "the
     * destination"; a given label is used as it is. {@code singleNode} says both ends snap to one node, so the route
     * never uses the network. {@code joinedInLength} says whether the straight connector to that node is part of the
     * route's geometry and length. Numbers are formatted with {@link Locale#ROOT}, matching .NET's invariant culture,
     * so the warning reads the same on every host.
     */
    static String describeNetworkAccess(
            String originLabel, double originKm, String destinationLabel, double destinationKm, double limitKm,
            boolean singleNode, boolean joinedInLength) {
        List<String> ends = new ArrayList<>(2);
        if (originKm > limitKm) {
            ends.add((originLabel != null ? originLabel : "The origin") + " is " + n0(originKm) + " km");
        }
        if (destinationKm > limitKm) {
            String label = destinationLabel != null
                    ? destinationLabel
                    : ends.isEmpty() ? "The destination" : "the destination";
            ends.add(label + " is " + n0(destinationKm) + " km");
        }
        if (ends.isEmpty()) {
            return null;
        }

        String connector = singleNode
                ? "Both ends snap to the same node, so the route is a straight line between them, which may cross land and is not a sailed track."
                : joinedInLength
                        ? "The route joins the network there in a straight line, counted in the length, which may cross land and is not a sailed track."
                        : "The route does not run to the requested point, so its length leaves part or all of the gap out.";
        return String.join(" and ", ends) + " from the nearest node of the maritime network, beyond the "
                + n0(limitKm) + " km networkAccessWarningKm. " + connector;
    }

    static GeoJsonFeature calculateStraightLeg(
            ResolvedLocation from,
            ResolvedLocation to,
            TransportMode mode,
            DistanceUnit units,
            Map<TransportMode, Double> speedsKmh) {
        Double speedKmh = speedsKmh.get(mode);
        if (speedKmh == null || speedKmh <= 0) {
            throw new IllegalArgumentException(
                    "No positive speed configured for mode " + mode + ". Set MovementRequest.getSpeedsKmh() for " + mode + ".");
        }

        List<Coordinate> coords = RouteNormalizer.normalizeRoute(List.of(from.coordinate(), to.coordinate()));
        double length = Haversine.calculatePathLength(coords, units);

        // Reuse the sea-leg duration helper by expressing the configured non-sea speed in knots.
        double speedKnots = speedKmh / DistanceUnit.KM.speedCoefficient();

        TradeRouterProperties properties = new TradeRouterProperties()
                .setLength(length)
                .setUnits(units.unitString())
                .setDurationHours(Haversine.calculateDurationHours(speedKnots, length, units))
                .setDistanceBasis("great_circle")
                .setDistanceSource("built_in")
                .setDurationBasis("assumed_speed")
                .setGeometryBasis("great_circle")
                .setPortOrigin(from.port())
                .setPortDest(to.port());
        return new GeoJsonFeature(GeoJsonGeometry.fromCoordinates(coords), properties);
    }

    /** A location as resolved for a movement, and the {@code location_warning} it gives the legs that touch it. */
    private record Resolution(ResolvedLocation resolved, String warning) {
    }

    /** Everything that shapes how a location with a code resolves, so a stop shared by two legs resolves once. */
    private record ResolutionKey(String code, Coordinate coordinate, String name) {
    }

    /** Two positions this close are the same place: the same tolerance the leg-chaining check uses. */
    static final double SAME_PLACE_KM = 0.001;

    /**
     * Codes the request uses as the end of a sea leg or as a declared port, and never as the end of an air leg or a
     * declared airport. UN/LOCODE files some city codes as the airport (CNSHA is Shanghai Hongqiao) while the port
     * list holds the city's port under the same code; for these codes the movement means the port. A code used both
     * ways keeps the default resolution, because every leg that touches it must start or end at one position.
     */
    private static Set<String> codesUsedOnlyAsSeaPorts(MovementRequest request) {
        Set<String> sea = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> air = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (MovementLeg leg : request.getLegs()) {
            addSeaOrAirUse(leg.from(), leg.fromKind(), leg.mode(), sea, air);
            addSeaOrAirUse(leg.to(), leg.toKind(), leg.mode(), sea, air);
        }
        sea.removeAll(air);
        return sea;
    }

    private static void addSeaOrAirUse(Location location, WaypointKind kind, TransportMode mode, Set<String> sea, Set<String> air) {
        String code = location.code();
        if (code == null) {
            return;
        }
        if (mode == TransportMode.SEA || kind == WaypointKind.PORT) {
            sea.add(code);
        }
        if (mode == TransportMode.AIR || kind == WaypointKind.AIRPORT) {
            air.add(code);
        }
    }

    private Resolution resolveLocation(
            Location location,
            MovementRequest request,
            Map<ResolutionKey, Resolution> resolvedByCode,
            Set<String> seaPortCodes) {
        // A location with a code is cached for the movement, keyed on everything that shapes how it resolves, so a
        // stop shared by two legs is looked up and checked once. A coordinate-only location needs no lookup.
        if (location.code() == null) {
            Resolution uncached = resolveUncached(location, request, seaPortCodes);
            uncached.resolved().coordinate().validate();
            return uncached;
        }

        ResolutionKey key = new ResolutionKey(location.code(), location.coordinate(), location.name());
        Resolution cached = resolvedByCode.get(key);
        if (cached != null) {
            return cached;
        }

        Resolution result = resolveUncached(location, request, seaPortCodes);
        result.resolved().coordinate().validate();
        resolvedByCode.put(key, result);
        return result;
    }

    /**
     * Exactly (0, 0) is the value systems store when a position was never captured. It lies in the open Atlantic off
     * West Africa, where no shipment is picked up or delivered, so it is treated as missing.
     */
    private static boolean isPlaceholder(Coordinate coordinate) {
        return coordinate.longitude() == 0.0 && coordinate.latitude() == 0.0;
    }

    /** The caller's {@link MovementRequest#getCoordinates()} entry for a code, unless absent or a (0, 0) placeholder. */
    private static Coordinate overrideOf(String code, MovementRequest request) {
        Coordinate coordinate = request.getCoordinates().get(code);
        return coordinate == null || isPlaceholder(coordinate) ? null : coordinate;
    }

    /**
     * Resolution order: an explicit coordinate on the location; {@link MovementRequest#getCoordinates()}; the
     * embedded port list when UN/LOCODE agrees it is the same place; the UN/LOCODE list when it carries
     * coordinates; the port list otherwise, unless UN/LOCODE names a different place; then
     * {@link MovementRequest#getResolver()}. A (0, 0) coordinate is a placeholder: it gives way to the code's
     * position when there is one.
     */
    private Resolution resolveUncached(Location location, MovementRequest request, Set<String> seaPortCodes) {
        Coordinate given = location.coordinate();
        if (given == null) {
            return resolveCodeWithOverride(location.code(), request, seaPortCodes);
        }

        if (isPlaceholder(given)) {
            return resolvePlaceholder(location, given, request, seaPortCodes);
        }

        ResolvedLocation resolved = atGivenCoordinate(location.code(), location.name(), given);
        return new Resolution(resolved,
                location.code() == null ? null : describeCoordinateMismatch(location.code(), given, request, seaPortCodes));
    }

    /**
     * A location at a caller-supplied coordinate. Its functions and name come from the code's records, but no port
     * record is attached, because the stored position may differ from the one supplied.
     */
    private ResolvedLocation atGivenCoordinate(String code, String name, Coordinate coordinate) {
        Port knownPort = code != null ? ports().getByCode(code, coordinate) : null;
        UnLocode knownLocation = code != null ? unLocodes().getByCode(code) : null;
        Set<LocationFunction> functions = functionsOf(knownLocation, knownPort);
        String resolvedName = name != null ? name
                : knownLocation != null ? knownLocation.name()
                : knownPort != null ? knownPort.name() : null;
        return new ResolvedLocation(code, resolvedName, coordinate, null, "coordinates", functions);
    }

    /**
     * (0, 0) given on a location gives way to the code's position, from {@link MovementRequest#getCoordinates()} or
     * the embedded lists, when there is one. Without a code, or with one nothing can place, it is used as given.
     * Either way the leg says so.
     */
    private Resolution resolvePlaceholder(Location location, Coordinate given, MovementRequest request, Set<String> seaPortCodes) {
        String code = location.code();
        if (code == null) {
            String subject = location.name() == null
                    ? "Coordinates (0, 0)"
                    : "Coordinates (0, 0) given for " + location.name();
            return new Resolution(atGivenCoordinate(null, location.name(), given),
                    subject + " are usually a placeholder for a missing position; they were used as given.");
        }

        String usedAsGiven = "Coordinates (0, 0) given for " + code + " are usually a placeholder, but " + code
                + " has no listed position to use instead, so they were used as given.";
        Resolution byCode;
        try {
            byCode = resolveCodeWithOverride(code, request, seaPortCodes);
        } catch (IllegalArgumentException e) {
            return new Resolution(atGivenCoordinate(code, location.name(), given), usedAsGiven);
        }

        ResolvedLocation listed = byCode.resolved();
        ResolvedLocation renamed = new ResolvedLocation(listed.code(),
                location.name() != null ? location.name() : listed.name(),
                listed.coordinate(), listed.port(), listed.source(), listed.functions());
        if (isPlaceholder(renamed.coordinate())) {
            return new Resolution(renamed, join(usedAsGiven, byCode.warning()));
        }

        String source = overrideOf(code, request) != null
                ? "its position in MovementRequest.getCoordinates() was used"
                : "the code's own position was used";
        return new Resolution(renamed, join(
                "Coordinates (0, 0) given for " + code + " are a placeholder and were ignored; " + source + ".",
                byCode.warning()));
    }

    /**
     * Resolves a code: the caller's {@link MovementRequest#getCoordinates()} entry wins outright, then the embedded
     * lists and the resolver. A (0, 0) entry is a placeholder and is skipped, unless nothing else can place the code.
     */
    private Resolution resolveCodeWithOverride(String code, MovementRequest request, Set<String> seaPortCodes) {
        Coordinate entry = request.getCoordinates().get(code);
        if (entry == null) {
            return new Resolution(
                    resolveCode(code, request.getResolver(), isDeclaredSeaPort(code, request), seaPortCodes.contains(code)),
                    null);
        }

        if (!isPlaceholder(entry)) {
            return new Resolution(atGivenCoordinate(code, null, entry), null);
        }

        try {
            return new Resolution(
                    resolveCode(code, request.getResolver(), isDeclaredSeaPort(code, request), seaPortCodes.contains(code)),
                    "MovementRequest.getCoordinates() gives (0, 0) for " + code
                            + ", a placeholder, so it was ignored and the code's own position was used.");
        } catch (IllegalArgumentException e) {
            return new Resolution(atGivenCoordinate(code, null, entry),
                    "MovementRequest.getCoordinates() gives (0, 0) for " + code + ", usually a placeholder, but " + code
                            + " has no listed position to use instead, so it was used as given.");
        }
    }

    /**
     * Describes coordinates given with a code that lie further than the request's tolerance from the code's
     * position: the caller's {@link MovementRequest#getCoordinates()} entry when there is one, otherwise the position
     * in the embedded lists. Codes the lists do not know, such as a caller's own site codes, are not checked, and the
     * resolver is not called for them.
     */
    private String describeCoordinateMismatch(String code, Coordinate given, MovementRequest request, Set<String> seaPortCodes) {
        if (request.getCoordinateCodeToleranceKm() == Double.POSITIVE_INFINITY) {
            return null;
        }

        Coordinate reference;
        String described;
        Coordinate overridden = overrideOf(code, request);
        if (overridden != null) {
            reference = overridden;
            described = "its position in MovementRequest.getCoordinates()";
        } else {
            ResolvedLocation listed;
            try {
                listed = resolveCode(code, null, isDeclaredSeaPort(code, request), seaPortCodes.contains(code));
            } catch (IllegalArgumentException e) {
                return null;
            }
            reference = listed.coordinate();
            described = listed.name() == null ? "its listed position" : "its listed position (" + listed.name() + ")";
        }

        double gapKm = Haversine.distanceKm(given, reference);
        if (gapKm <= request.getCoordinateCodeToleranceKm()) {
            return null;
        }

        return "Coordinates given for " + code + " lie " + n0(gapKm) + " km from " + described + ", beyond the "
                + n0(request.getCoordinateCodeToleranceKm()) + " km tolerance; the coordinates were used."
                + " Check that the code and coordinates name the same place.";
    }

    /** A caller who declares the sea-port function for a code means the port, so the port list stands. */
    private static boolean isDeclaredSeaPort(String code, MovementRequest request) {
        Set<LocationFunction> declared = request.getAdditionalLocationFunctions().get(code);
        return declared != null && declared.contains(LocationFunction.SEA_PORT);
    }

    private static String join(String first, String second) {
        return first == null ? second : second == null ? first : first + " " + second;
    }

    /**
     * A whole number with comma thousands separators, as .NET's {@code N0} format writes it in the invariant culture.
     * Like .NET, it rounds the exact binary value and breaks an exact half to even, so 2.5 is "2", and a negative
     * value that rounds to zero keeps its sign, as in "-0".
     */
    static String n0(double value) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        // DecimalFormat is not thread-safe, so each call makes its own.
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        return format.format(value);
    }

    private static Set<LocationFunction> functionsOf(UnLocode knownLocation, Port knownPort) {
        if (knownLocation != null) {
            return knownLocation.functions();
        }
        return knownPort == null ? null : SEA_PORT_ONLY;
    }

    @Override
    public ResolvedLocation locate(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Location code cannot be null or whitespace.");
        }
        return resolveCode(code.trim().toUpperCase(Locale.ROOT), null, false, false);
    }

    private ResolvedLocation resolveCode(String code, LocationResolver resolver, boolean declaredSeaPort, boolean usedAsSeaPort) {
        UnLocode unLocode = unLocodes().getByCode(code);
        Port port = selectPortRecord(code, () -> unLocode);

        // The port list has positions tuned to the lane network, so it wins when UN/LOCODE agrees on the name.
        // When the names disagree (the port list's CNSHG is Sanshan, UN/LOCODE's is Shanghai Pt) UN/LOCODE wins.
        // It also wins when the port list puts a same-named place far from the UN/LOCODE position: that is a
        // namesake filed under the code, such as the port list's USPIT, Pilottown in Louisiana, not Pittsburgh.
        // And it wins when it records the code as a named airport with a position, because the port-list record is
        // then the city's port filed under the airport's IATA code: UN/LOCODE's CNNGB is Ningbo Lishe International
        // Apt, 11 km from the port list's Ningbo, whose own code is CNNBO. A caller who declares the sea-port
        // function for the code in MovementRequest.getAdditionalLocationFunctions() means the port, so the port list
        // stands. So does a movement that uses the code only at the end of sea legs, when the port-list record lies
        // within PORT_LIST_SEA_ACCESS_KM of the maritime network; further away it is inland, such as the port list's
        // CNCGO, Zhengzhou, or USTUS, Tucson, and the code stays the airport. The port-list record used for a port
        // carries the sea-port function.
        boolean namedAirport = unLocode != null && unLocode.coordinate() != null && isNamedAirport(unLocode);
        // The network check only matters for a named airport, so it is skipped otherwise: a road-only movement with a
        // port waypoint need not load the maritime graph.
        boolean portIsOtherFacility = namedAirport
                && !(declaredSeaPort || (usedAsSeaPort && port != null && reachesSeaNetwork(port)));
        if (port != null && !portIsOtherFacility && (unLocode == null || namesAgree(port.name(), unLocode.name()))
                && (unLocode == null || unLocode.coordinate() == null
                        || Haversine.distanceKm(port.coordinate(), unLocode.coordinate()) <= PORT_LIST_NAMESAKE_KM)) {
            Set<LocationFunction> functions = unLocode != null ? unLocode.functions() : SEA_PORT_ONLY;
            if (namedAirport) {
                EnumSet<LocationFunction> withSeaPort = EnumSet.of(LocationFunction.SEA_PORT);
                withSeaPort.addAll(functions);
                functions = withSeaPort;
            }
            return new ResolvedLocation(code, port.name(), port.coordinate(), port, "ports", functions);
        }

        if (unLocode != null && unLocode.coordinate() != null) {
            return new ResolvedLocation(code, unLocode.name(), unLocode.coordinate(), null, "unlocode", unLocode.functions());
        }

        // With no UN/LOCODE position to measure against, the name is the only evidence that the port list's record is
        // the place UN/LOCODE files under the code: the port list's USAAB is Bell Bay, UN/LOCODE's is Anamosa.
        boolean portIsNamesake = port != null && unLocode != null && !namesProbablyAgree(port.name(), unLocode.name());
        if (port != null && !portIsNamesake) {
            return new ResolvedLocation(code, port.name(), port.coordinate(), port, "ports",
                    unLocode != null ? unLocode.functions() : SEA_PORT_ONLY);
        }

        if (resolver != null) {
            Optional<LocationResolver.Resolution> fromResolver = resolver.tryResolve(code);
            if (fromResolver.isPresent()) {
                LocationResolver.Resolution resolution = fromResolver.get();
                return new ResolvedLocation(code, resolution.name(), resolution.coordinate(), null, "resolver");
            }
        }

        String known = unLocode != null
                ? "UN/LOCODE knows '" + code + "' as " + unLocode.name() + " (" + describeFunctions(unLocode.functions())
                        + ") but publishes no coordinates for it."
                : "Location '" + code + "' is in neither the embedded port list nor the UN/LOCODE list.";
        if (portIsNamesake) {
            known += " The port list's " + code + ", " + port.name() + ", is a different place.";
        }
        throw new IllegalArgumentException(known + " Add its coordinate to MovementRequest.getCoordinates() or supply a LocationResolver.");
    }

    /**
     * How far a same-named port-list position may lie from the code's UN/LOCODE position and still be taken as the
     * same place. A harbour can sit some way from the town UN/LOCODE places, as Cabo Negro (CLCNX) does at 49 km,
     * but a port-list entry further away than this is a namesake filed under the code.
     */
    private static final double PORT_LIST_NAMESAKE_KM = 50.0;

    /**
     * How far a port-list record may lie from the nearest maritime network node and still be taken as a sea port for
     * a code UN/LOCODE files as an airport. The coastal ports filed under airport codes, such as Shanghai and
     * Guangzhou, lie within 50 km; the others, inland cities such as Zhengzhou and Tucson and river ports the network
     * does not reach, such as Nanjing, lie 78 to 1,282 km away. TradeRouterOptions.DEFAULT_NETWORK_ACCESS_WARNING_KM
     * is documented as matching this value; review it when this changes.
     */
    private static final double PORT_LIST_SEA_ACCESS_KM = 50.0;

    private boolean reachesSeaNetwork(Port port) {
        MaritimeGraph maritime = graph();
        return Haversine.distanceKm(port.coordinate(), maritime.getCoordinate(maritime.findNearestNode(port.coordinate())))
                <= PORT_LIST_SEA_ACCESS_KM;
    }

    /**
     * Whether UN/LOCODE files the code as an airport and nothing on the water: the airport function without the
     * sea-port function (after the sea-port supplement), and a name containing the word "Apt" or "Airport".
     */
    private static boolean isNamedAirport(UnLocode unLocode) {
        return unLocode.functions().contains(LocationFunction.AIRPORT)
                && !unLocode.functions().contains(LocationFunction.SEA_PORT)
                && AIRPORT_NAME_WORD.matcher(unLocode.name()).find();
    }

    // Unicode word boundaries, as .NET's \b uses. UNICODE_CHARACTER_CLASS would also fold case the Unicode way, so
    // that dotless i matched i, which .NET's culture-invariant IgnoreCase does not; the letters are spelled out in
    // both cases instead.
    private static final Pattern AIRPORT_NAME_WORD = Pattern.compile(
            "\\b(?:[Aa][Pp][Tt]|[Aa][Ii][Rr][Pp][Oo][Rr][Tt])\\b", Pattern.UNICODE_CHARACTER_CLASS);

    private static boolean namesAgree(String portName, String unLocodeName) {
        String a = normaliseName(portName);
        String b = normaliseName(unLocodeName);
        if (a.length() < 4 || b.length() < 4) {
            return a.equals(b);
        }
        return a.equals(b) || a.startsWith(b) || b.startsWith(a);
    }

    private static String normaliseName(String name) {
        String decomposed = Normalizer.normalize(name, Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.isLetter(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    /**
     * A looser test than {@link #namesAgree}, for when no position can confirm the match. Ignoring words such as
     * Port, Terminal and Saint, the names agree when one contains the other or they differ by a spelling variant, as
     * Haerbin and Harbin or Nikolaevsk and Nikolayevsk do. Laguna Beach and Latrobe do not.
     */
    private static boolean namesProbablyAgree(String portName, String unLocodeName) {
        if (namesAgree(portName, unLocodeName)) {
            return true;
        }
        List<String> a = nameWords(portName);
        List<String> b = nameWords(unLocodeName);
        String joinedA = String.join("", a);
        String joinedB = String.join("", b);
        if (Math.min(joinedA.length(), joinedB.length()) >= 4
                && (joinedA.contains(joinedB) || joinedB.contains(joinedA) || spellingVariants(joinedA, joinedB))) {
            return true;
        }
        for (String x : a) {
            for (String y : b) {
                if (spellingVariants(x, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final Set<String> GENERIC_NAME_WORDS = Set.of(
            "terminal", "marine", "port", "pt", "puerto", "harbour", "harbor", "havn", "oil", "apt", "airport",
            "international", "intl", "island", "pulau", "refinery", "east", "west", "north", "south", "new",
            "saint", "st", "de", "la", "the", "on", "na");

    private static List<String> nameWords(String name) {
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        String decomposed = Normalizer.normalize(name, Normalizer.Form.NFD);
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.isLetter(c)) {
                word.append(Character.toLowerCase(c));
            } else if (c == '\'' || c == '\u2019' || Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            } else if (word.length() > 0) {
                words.add(word.toString());
                word.setLength(0);
            }
        }
        if (word.length() > 0) {
            words.add(word.toString());
        }
        words.removeIf(GENERIC_NAME_WORDS::contains);
        return words;
    }

    /** Words of at least four letters within one edit per four letters of the shorter. */
    private static boolean spellingVariants(String a, String b) {
        int shorter = Math.min(a.length(), b.length());
        int allowed = Math.max(1, shorter / 4);
        return shorter >= 4 && editDistance(a, b) <= allowed;
    }

    private static int editDistance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                current[j] = Math.min(Math.min(previous[j] + 1, current[j - 1] + 1),
                        previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    private static String describeFunctions(Set<LocationFunction> functions) {
        if (functions == null || functions.isEmpty()) {
            return "no recorded function";
        }
        List<String> parts = new ArrayList<>(4);
        if (functions.contains(LocationFunction.SEA_PORT)) {
            parts.add("sea port");
        }
        if (functions.contains(LocationFunction.AIRPORT)) {
            parts.add("airport");
        }
        if (functions.contains(LocationFunction.RAIL_TERMINAL)) {
            parts.add("rail terminal");
        }
        if (functions.contains(LocationFunction.ROAD_TERMINAL)) {
            parts.add("road terminal");
        }
        if (functions.contains(LocationFunction.MULTIMODAL)) {
            parts.add("multimodal");
        }
        if (parts.isEmpty()) {
            List<String> identifiers = new ArrayList<>();
            for (LocationFunction function : functions) {
                identifiers.add(function.identifier());
            }
            parts.add(String.join(", ", identifiers));
        }
        return String.join(", ", parts);
    }

    private static MaritimeGraph validateGraph(MaritimeGraph graph) {
        if (graph == null) {
            throw new IllegalStateException("The graph factory returned null.");
        }
        if (!graph.isReadOnly()) {
            throw new IllegalStateException("The graph factory must return a graph finalized with buildIndex().");
        }
        return graph;
    }

    private static void validateMovement(MovementRequest request) {
        if (request.getLegs() == null || request.getLegs().isEmpty()) {
            throw new IllegalArgumentException("A movement needs at least one leg.");
        }
        if (request.getEmissions() == null) {
            throw new IllegalArgumentException("Movement emissions cannot be null.");
        }
        if (request.getRoadDistanceEstimator() == null) {
            throw new IllegalArgumentException("Movement road-distance estimator cannot be null.");
        }
        if (request.getRoadRoutingMode() == null) {
            throw new IllegalArgumentException("Movement road-routing mode is unknown.");
        }
        if (request.getRoadDurationMode() == null) {
            throw new IllegalArgumentException("Movement road-duration mode is unknown.");
        }
        if (request.getRailRoutingMode() == null) {
            throw new IllegalArgumentException("Movement rail-routing mode is unknown.");
        }
        if (!Double.isFinite(request.getRailNetworkSnapKm()) || request.getRailNetworkSnapKm() < 0) {
            throw new IllegalArgumentException(
                    "Rail network snap distance must be finite and non-negative. Received: " + request.getRailNetworkSnapKm());
        }
        if (!(request.getCoordinateCodeToleranceKm() >= 0.0)) {
            throw new IllegalArgumentException(
                    "Coordinate and code tolerance must be non-negative. Received: " + request.getCoordinateCodeToleranceKm());
        }
        request.getEmissions().validate();
        validatePositiveOptional(request.getCargoTonnes(), "cargoTonnes");
        validatePositiveOptional(request.getCargoTeu(), "cargoTeu");
        if (!Double.isFinite(request.getPortDwellHours()) || request.getPortDwellHours() < 0) {
            throw new IllegalArgumentException(
                    "Port dwell must be finite and non-negative. Received: " + request.getPortDwellHours());
        }
        Double allowance = request.getSeaOperationalAllowance();
        if (allowance != null && (!Double.isFinite(allowance) || allowance < 0)) {
            throw new IllegalArgumentException(
                    "Sea operational allowance must be finite and non-negative. Received: " + allowance);
        }
        if (!Double.isFinite(request.getTransshipmentConnectionHours()) || request.getTransshipmentConnectionHours() < 0) {
            throw new IllegalArgumentException(
                    "Transshipment connection time must be finite and non-negative. Received: "
                            + request.getTransshipmentConnectionHours());
        }
        validateHours(request.getRailOriginTerminalHours(), "Rail origin terminal time");
        validateHours(request.getRailDestinationTerminalHours(), "Rail destination terminal time");
        validateHours(request.getRailInterchangeHours(), "Rail interchange time");
        validateHours(request.getRailBorderCrossingHours(), "Rail border-crossing time");
        if (request.getSpeedsKmh().containsKey(TransportMode.SEA)) {
            throw new IllegalArgumentException(
                    "Sea speed is taken from SeaOptions.getSpeedKnots(); remove the SEA entry from getSpeedsKmh().");
        }

        for (Map.Entry<TransportMode, Double> entry : request.getSpeedsKmh().entrySet()) {
            TransportMode mode = entry.getKey();
            Double speed = entry.getValue();
            if (mode == null || mode == TransportMode.SEA) {
                throw new IllegalArgumentException("SpeedsKmh contains unsupported mode '" + mode + "'.");
            }
            if (speed == null || !Double.isFinite(speed) || speed <= 0) {
                throw new IllegalArgumentException("Speed for " + mode.displayName() + " must be finite and positive. Received: " + speed);
            }
        }

        (request.getSeaOptions() == null ? new TradeRouterOptions() : request.getSeaOptions()).validate();
        List<MovementLeg> legs = request.getLegs();
        for (int i = 0; i < legs.size(); i++) {
            MovementLeg leg = legs.get(i);
            if (leg == null) {
                throw new IllegalArgumentException("Movement leg " + (i + 1) + " is null.");
            }
        }

        // Pickup legs come first and delivery legs last, each run's legs together. Throws when they do not.
        MovementTopology.build(legs);

        for (Map.Entry<String, Coordinate> entry : request.getCoordinates().entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new IllegalArgumentException("Movement coordinate keys cannot be blank.");
            }
            if (entry.getValue() == null) {
                throw new IllegalArgumentException("Movement coordinate for '" + entry.getKey() + "' cannot be null.");
            }
            entry.getValue().validate();
        }

        for (Map.Entry<String, Set<LocationFunction>> entry : request.getAdditionalLocationFunctions().entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new IllegalArgumentException("Additional location function keys cannot be blank.");
            }
            // Iterate rather than call contains(null): immutable sets such as Set.of reject a null probe.
            if (entry.getValue() == null || entry.getValue().stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Additional location functions for " + entry.getKey() + " cannot be null.");
            }
        }

        RoadLegs.validateOverrides(request, request.getRoadRouteOverrides(), TransportMode.ROAD);
        RoadLegs.validateOverrides(request, request.getRailRouteOverrides(), TransportMode.RAIL);
        for (Map.Entry<Integer, Integer> entry : request.getRailInterchangeCounts().entrySet()) {
            Integer sequence = entry.getKey();
            if (sequence == null || sequence < 1 || sequence > legs.size() || legs.get(sequence - 1).mode() != TransportMode.RAIL) {
                throw new IllegalArgumentException("Rail interchange count sequence " + sequence + " does not refer to a rail leg.");
            }
            if (entry.getValue() == null || entry.getValue() < 0) {
                throw new IllegalArgumentException(
                        "Rail interchange count for leg " + sequence + " must be non-negative. Received: " + entry.getValue());
            }
        }
    }

    private static void validateHours(double value, String description) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(description + " must be finite and non-negative. Received: " + value);
        }
    }

    private static void validatePositiveOptional(Double value, String name) {
        if (value != null && (!Double.isFinite(value) || value <= 0)) {
            throw new IllegalArgumentException(
                    "Cargo amount must be finite and positive when supplied. " + name + " was " + value + ".");
        }
    }

    private static void validateWaypoint(
            int sequence,
            String endpoint,
            WaypointKind waypointKind,
            TransportMode mode,
            ResolvedLocation location,
            Map<String, Set<LocationFunction>> additionalFunctions) {
        if (location.functions() == null) {
            return;
        }

        Set<LocationFunction> functions = location.functions();
        Set<LocationFunction> declared = location.code() != null ? additionalFunctions.get(location.code()) : null;
        if (declared != null && !declared.isEmpty()) {
            Set<LocationFunction> combined = EnumSet.noneOf(LocationFunction.class);
            combined.addAll(functions);
            combined.addAll(declared);
            functions = combined;
        }
        Set<LocationFunction> requiredByKind = switch (waypointKind) {
            case UNSPECIFIED, PLACE -> LocationFunction.NONE;
            case PORT -> SEA_PORT_ONLY;
            case AIRPORT -> AIRPORT_ONLY;
            case STATION -> RAIL_TERMINAL_ONLY;
            case TERMINAL -> TERMINAL_FUNCTIONS;
            case DEPOT -> DEPOT_FUNCTIONS;
        };

        if (!requiredByKind.isEmpty() && Collections.disjoint(functions, requiredByKind)) {
            throw new IllegalArgumentException(
                    "Leg " + sequence + " " + endpoint + " location " + location.label() + " is declared as "
                            + waypointKind.displayName() + ", but UN/LOCODE records " + describeFunctions(functions) + ". "
                            + ADDITIONAL_FUNCTIONS_HINT);
        }

        Set<LocationFunction> requiredByMode = switch (mode) {
            case SEA -> SEA_PORT_ONLY;
            case AIR -> AIRPORT_ONLY;
            // Multimodal facilities and inland container depots are commonly rail-served.
            case RAIL -> RAIL_SERVED;
            case ROAD -> LocationFunction.NONE;
        };
        if (!requiredByMode.isEmpty() && Collections.disjoint(functions, requiredByMode)) {
            throw new IllegalArgumentException(
                    "Leg " + sequence + " uses " + mode.displayName() + ", but its " + endpoint + " location " + location.label()
                            + " is recorded as " + describeFunctions(functions) + " rather than a compatible "
                            + mode.wireString() + " terminal. " + ADDITIONAL_FUNCTIONS_HINT);
        }
    }
}
