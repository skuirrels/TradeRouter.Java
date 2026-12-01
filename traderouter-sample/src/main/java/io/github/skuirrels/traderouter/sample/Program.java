package io.github.skuirrels.traderouter.sample;

import io.github.skuirrels.traderouter.DefaultTradeRouterEngine;
import io.github.skuirrels.traderouter.TradeRouterOptions;
import io.github.skuirrels.traderouter.TradeRoutes;
import io.github.skuirrels.traderouter.caching.CachingRoadRouteProvider;
import io.github.skuirrels.traderouter.caching.DistributedCache;
import io.github.skuirrels.traderouter.caching.DistributedRoadRouteCache;
import io.github.skuirrels.traderouter.caching.RoadRouteCacheOptions;
import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.common.DistanceUnit;
import io.github.skuirrels.traderouter.common.Haversine;
import io.github.skuirrels.traderouter.geojson.GeoJsonFeature;
import io.github.skuirrels.traderouter.graph.MaritimeGraph;
import io.github.skuirrels.traderouter.movements.GoogleRoutesRoadRouteProvider;
import io.github.skuirrels.traderouter.movements.MovementPlan;
import io.github.skuirrels.traderouter.movements.MovementRequest;
import io.github.skuirrels.traderouter.movements.MovementResult;
import io.github.skuirrels.traderouter.movements.OsrmRoadRouteProvider;
import io.github.skuirrels.traderouter.movements.ResolvedLocation;
import io.github.skuirrels.traderouter.movements.RoadRouteProvider;
import io.github.skuirrels.traderouter.movements.RoadRouteRequest;
import io.github.skuirrels.traderouter.movements.RoadRouteResult;
import io.github.skuirrels.traderouter.movements.RoadRoutingMode;
import io.github.skuirrels.traderouter.movements.TransportMode;
import io.github.skuirrels.traderouter.movements.Waypoint;
import io.github.skuirrels.traderouter.passages.Passage;
import io.github.skuirrels.traderouter.ports.AreaFeature;
import io.github.skuirrels.traderouter.ports.PortParameters;
import io.github.skuirrels.traderouter.ports.PortProps;

import java.math.RoundingMode;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * TradeRouter.Java sample: exercises each public entry point and prints the results.
 * Run with: {@code mvn -q -pl traderouter-sample exec:java}
 * Pass {@code --geojson} to print the full GeoJSON feature for the first route.
 */
public final class Program {
    private Program() {
    }

    private static final String OSRM_URL_VARIABLE = "TRADEROUTER_OSRM_URL";
    private static final String CACHE_PARTITION_VARIABLE = "TRADEROUTER_ROAD_CACHE_PARTITION";
    private static final String CACHE_DAYS_VARIABLE = "TRADEROUTER_ROAD_CACHE_DAYS";
    private static final String CACHED_OSRM_TITLE =
            "18. Two movements sharing the Gatwick to Heathrow leg through a road-route cache";
    private static final String GOOGLE_API_KEY_VARIABLE = "TRADEROUTER_GOOGLE_MAPS_API_KEY";

    public static void main(String[] args) {
        boolean printGeoJson = Arrays.stream(args).anyMatch(arg -> arg.equalsIgnoreCase("--geojson"));

        System.out.println("TradeRouter.Java sample");
        System.out.println("=".repeat(60));

        // 1. Coordinates in, GeoJSON feature out. This is how to route a place by position: pass its longitude and
        //    latitude yourself, for a location the embedded data does not know or when you hold exact positions.
        //    Marseille and Cape Town are FRMRS and ZACPT in the data; this pair is kept as coordinates because it is
        //    the reference route the routing tests are measured against. Every other example names places by code.
        long started = System.nanoTime();
        Coordinate marseille = new Coordinate(5.333333, 43.333333);
        Coordinate capeTown = new Coordinate(18.366667, -33.916667);
        GeoJsonFeature route = TradeRoutes.calculate(marseille, capeTown, new TradeRouterOptions().setAppendOriginDestination(true));
        long coldStartMs = (System.nanoTime() - started) / 1_000_000;

        print("1. Marseille to Cape Town, given as coordinates",
                n1(route.properties().getLength()) + " " + route.properties().getUnits() + ", "
                        + n1(route.properties().getDurationHours()) + " h at 16 kn, "
                        + positionCount(route) + " points, cold start " + coldStartMs + " ms");

        // 2. Passage restrictions: Jebel Ali to St John's, Antigua, avoiding Suez, so the route goes round the Cape.
        GeoJsonFeature viaCape = TradeRoutes.calculate(at("AEJEA"), at("AGSJO"),
                new TradeRouterOptions().setRestrictions(Passage.SUEZ).setReturnPassages(true));
        print("2. AEJEA Jebel Ali to AGSJO St John's avoiding Suez",
                n0(viaCape.properties().getLength()) + " km via " + passageNames(viaCape.properties().getTraversedPassages()));

        // 2b. The Northwest Passage stays closed when you replace the restrictions; setAllowNorthwest opens it.
        GeoJsonFeature suezClosed = TradeRoutes.calculate(at("NLRTM"), at("JPYOK"),
                new TradeRouterOptions().setRestrictions(Passage.SUEZ).setReturnPassages(true));
        GeoJsonFeature arctic = TradeRoutes.calculate(at("NLRTM"), at("JPYOK"),
                new TradeRouterOptions().setReturnPassages(true).setAllowNorthwest(true));
        print("2b. NLRTM Rotterdam to JPYOK Yokohama, Suez closed, then with AllowNorthwest",
                n0(suezClosed.properties().getLength()) + " km via " + passageNames(suezClosed.properties().getTraversedPassages()) + "; "
                        + n0(arctic.properties().getLength()) + " km via " + passageNames(arctic.properties().getTraversedPassages()));

        // 3. Port codes (UN/LOCODE) straight into the port-to-port overload.
        GeoJsonFeature portToPort = TradeRoutes.calculate("FRLEH", "CNTSN");
        print("3. FRLEH to CNTSN by port code",
                portToPort.properties().getPortOrigin().name() + " to " + portToPort.properties().getPortDest().name()
                        + ", " + n0(portToPort.properties().getLength()) + " km");

        // 4. Inland places resolved to the nearest container terminals.
        GeoJsonFeature viaPorts = TradeRoutes.calculate(at("FRPAR"), at("JPTYO"), new TradeRouterOptions()
                .setIncludePorts(true)
                .setAppendOriginDestination(true)
                .setPortParameters(new PortParameters().setOnlyTerminals(true)));
        print("4. FRPAR Paris to JPTYO Tokyo via nearest terminals",
                viaPorts.properties().getPortOrigin().portCode() + " (" + viaPorts.properties().getPortOrigin().name() + ") to "
                        + viaPorts.properties().getPortDest().portCode() + " (" + viaPorts.properties().getPortDest().name() + "), "
                        + n0(viaPorts.properties().getLength()) + " km");

        // 5. Alternative algorithm and units.
        GeoJsonFeature transPacific = TradeRoutes.calculate(at("JPYOK"), at("USLAX"),
                new TradeRouterOptions().setUnits(DistanceUnit.NAUTICAL_MILES).setAlgorithm(TradeRouterOptions.ASTAR));
        print("5. JPYOK Yokohama to USLAX Los Angeles, A*, nautical miles",
                n0(transPacific.properties().getLength()) + " " + transPacific.properties().getUnits() + ", "
                        + transPacific.geometry().type() + " split at the antimeridian");

        // 6. Unreachable when every passage is closed: null geometry, zero length.
        GeoJsonFeature blocked = TradeRoutes.calculate(at("SGSIN"), at("GRPIR"),
                new TradeRouterOptions().setRestrictions(Passage.SUEZ, Passage.GIBRALTAR));
        print("6. SGSIN Singapore to GRPIR Piraeus with Suez and Gibraltar closed",
                positionCount(blocked) + " points, " + blocked.properties().getLength() + " km");

        // 7. Preferred ports per area: one route per port share. The polygon is Belgium's border, so it is coordinates.
        List<Coordinate> belgium = List.of(
                new Coordinate(2.539, 51.129), new Coordinate(2.658, 50.797), new Coordinate(3.123, 50.780), new Coordinate(4.180, 50.029),
                new Coordinate(4.885, 50.153), new Coordinate(4.844, 49.817), new Coordinate(5.368, 49.660), new Coordinate(5.463, 49.502),
                new Coordinate(5.839, 49.606), new Coordinate(5.738, 49.963), new Coordinate(6.413, 50.380), new Coordinate(5.740, 50.813),
                new Coordinate(5.823, 51.124), new Coordinate(4.706, 51.474), new Coordinate(3.830, 51.621), new Coordinate(3.315, 51.346),
                new Coordinate(2.539, 51.129));
        AreaFeature areaBelgium = new AreaFeature(belgium, "BE", List.of(new PortProps("BEANR", 250), new PortProps("FRLEH", 200)));
        List<GeoJsonFeature> routes = TradeRoutes.calculateRoutes(at("BEBRU"), at("JPTYO"), new TradeRouterOptions()
                .setIncludePorts(true)
                .setPortParameters(new PortParameters().setPortsInAreasFrom(List.of(areaBelgium))));
        List<String> shares = new ArrayList<>();
        for (GeoJsonFeature r : routes) {
            shares.add(r.properties().getPortOrigin().portCode() + " share "
                    + Math.round(r.properties().getPortOrigin().share() * 100) + "%: "
                    + n0(r.properties().getLength()) + " km");
        }
        print("7. BEBRU Brussels to JPTYO Tokyo with weighted preferred ports", String.join("; ", shares));

        // 8. GeoJSON output, ready for Leaflet, Mapbox or any GIS tool.
        String geoJson = route.toJson(printGeoJson);
        print("8. GeoJSON", printGeoJson
                ? System.lineSeparator() + geoJson
                : n0(geoJson.length()) + " characters, first 100: " + geoJson.substring(0, 100) + "...");

        // 9. The README diagram's worked example: Shanghai to London, following each step.
        ResolvedLocation shanghai = TradeRoutes.locate("CNSHG");
        ResolvedLocation london = TradeRoutes.locate("GBLON");
        MaritimeGraph graph = DefaultTradeRouterEngine.getDefault().graph();
        Coordinate shanghaiLane = graph.getCoordinate(graph.findNearestNode(shanghai.coordinate()));
        Coordinate londonLane = graph.getCoordinate(graph.findNearestNode(london.coordinate()));
        GeoJsonFeature lanePath = TradeRoutes.calculate(shanghai.coordinate(), london.coordinate(), new TradeRouterOptions().setReturnPassages(true));
        GeoJsonFeature finished = TradeRoutes.calculate(shanghai.coordinate(), london.coordinate(), new TradeRouterOptions().setAppendOriginDestination(true));
        String nl = System.lineSeparator();
        print("9. CNSHG Shanghai to GBLON London, step by step",
                "request        CNSHG " + shanghai.name() + " (" + shanghai.source() + ") to GBLON " + london.name() + " (" + london.source() + "), km, 16 knots" + nl
                        + "   snap           Shanghai lane point " + n1(Haversine.distance(shanghai.coordinate(), shanghaiLane)) + " km away, London lane point "
                        + n1(Haversine.distance(london.coordinate(), londonLane)) + " km away" + nl
                        + "   shortest path  " + positionCount(lanePath) + " lane points, " + n0(lanePath.properties().getLength()) + " km via "
                        + passageNames(lanePath.properties().getTraversedPassages()) + nl
                        + "   finished route " + positionCount(finished) + " points, " + n0(finished.properties().getLength()) + " km, "
                        + n1(finished.properties().getDurationHours()) + " h" + nl
                        + "   result         GeoJSON Feature, " + n0(finished.toJson().length()) + " characters");

        // 10 to 15. Multi-leg movements built with the fluent plan. Sea legs use the maritime network; road legs use a
        //    configured provider or the labelled built-in circuity estimate. Air legs use great-circle distance.
        //    Every code resolves from the embedded port list or UN/LOCODE list, so examples do not embed coordinates.
        //    Gatwick (GBLGW), Shanghai Railway Station (CNSHZ) and Melrose (AUMRS) have no coordinates in the UNECE
        //    list; the library's supplement file fills them from cited sources. AUMRS is Melrose, an inland South
        //    Australian town about 800 km from Melbourne, so its delivery leg is by road.

        printMovement(
                "10. Movement with one sea leg",
                MovementPlan
                        .from(Waypoint.place("GBLGW"))
                        .pickupTo(Waypoint.port("GBFXT"), TransportMode.ROAD)
                        .thenTo(Waypoint.port("CNSHG"), TransportMode.SEA)
                        .deliverTo(Waypoint.place("CNSHZ"), TransportMode.ROAD),
                20.0, null);

        printMovement(
                "11. Movement with several sea legs, a light 12 t load in one 40-foot container",
                MovementPlan
                        .from(Waypoint.place("GBLGW"))
                        .pickupTo(Waypoint.port("GBFXT"), TransportMode.ROAD)
                        .thenTo(Waypoint.port("SGSIN"), TransportMode.SEA)
                        .thenTo(Waypoint.port("AUMEL"), TransportMode.SEA)
                        .deliverTo(Waypoint.place("AUMRS"), TransportMode.ROAD),
                12.0, 2.0);

        MovementPlan airPlan = MovementPlan
                .from(Waypoint.place("GBLGW"))
                .pickupTo(Waypoint.airport("GBLHR"), TransportMode.ROAD)
                .thenTo(Waypoint.airport("AUMEL"), TransportMode.AIR)
                .deliverTo(Waypoint.place("AUMRS"), TransportMode.ROAD);
        MovementRequest airRequest = MovementRequest.of(airPlan)
                .setSeaOptions(new TradeRouterOptions().setReturnPassages(true))
                .setCargoTonnes(20.0)
                .setRoadRoutingMode(RoadRoutingMode.ESTIMATE_ONLY);
        printMovementResult("12. Movement with an air leg using built-in road estimates", TradeRoutes.calculateMovement(airRequest));

        MovementPlan roadPlan = MovementPlan
                .from(Waypoint.place("GBLGW"))
                .pickupTo(Waypoint.airport("GBLHR"), TransportMode.ROAD);
        MovementRequest estimatedRoadRequest = MovementRequest.of(roadPlan)
                .setCargoTonnes(20.0)
                .setRoadRoutingMode(RoadRoutingMode.ESTIMATE_ONLY);
        printMovementResult("13. Gatwick to Heathrow using the built-in road estimate", TradeRoutes.calculateMovement(estimatedRoadRequest));

        // The JDK 21 HttpClient is AutoCloseable; closing it stops its selector thread, as .NET disposes its client.
        // Example 18 reuses the OSRM provider from examples 14 and 15, so the client stays open until it has run.
        try (HttpClient osrmHttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            OsrmRoadRouteProvider osrmRoadRouteProvider = printOsrmExamples(roadPlan, osrmHttpClient);
            printGoogleRoutesExamples(roadPlan);
            printCachedOsrmExample(roadPlan, osrmRoadRouteProvider);
        }
    }

    // Prints examples 14 and 15 and returns the OSRM provider, or null when TRADEROUTER_OSRM_URL is not set.
    private static OsrmRoadRouteProvider printOsrmExamples(MovementPlan roadPlan, HttpClient osrmHttpClient) {
        String osrmUrl = System.getenv(OSRM_URL_VARIABLE);
        if (osrmUrl == null || osrmUrl.isBlank()) {
            String skippedOsrm = "Skipped: set " + OSRM_URL_VARIABLE + "=http://127.0.0.1:5000 after starting OSRM as shown in the README.";
            print("14. Gatwick to Heathrow using an OSRM container", skippedOsrm);
            print("15. Cape Town to Guildford via Johannesburg and Heathrow using an OSRM container", skippedOsrm);
            return null;
        }

        URI osrmBaseUri;
        try {
            osrmBaseUri = new URI(osrmUrl.trim());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(OSRM_URL_VARIABLE + " must be an absolute HTTP or HTTPS URI. Received: " + osrmUrl, e);
        }
        if (!osrmBaseUri.isAbsolute()) {
            throw new IllegalArgumentException(OSRM_URL_VARIABLE + " must be an absolute HTTP or HTTPS URI. Received: " + osrmUrl);
        }

        var osrmRoadRouteProvider = new OsrmRoadRouteProvider(
                osrmHttpClient,
                osrmBaseUri,
                OsrmRoadRouteProvider.DEFAULT_PROFILE,
                System.getenv("TRADEROUTER_OSRM_DATA_VERSION"),
                OsrmRoadRouteProvider.DEFAULT_MAXIMUM_SNAP_DISTANCE_METERS,
                Duration.ofSeconds(5));
        MovementRequest osrmRoadRequest = MovementRequest.of(roadPlan)
                .setCargoTonnes(20.0)
                .setRoadRouteProvider(osrmRoadRouteProvider)
                .setRoadRoutingMode(RoadRoutingMode.REQUIRE_NETWORK);
        printMovementResult("14. Gatwick to Heathrow using an OSRM container", TradeRoutes.calculateMovementAsync(osrmRoadRequest).join());

        MovementPlan capeTownToGuildfordPlan = MovementPlan
                .from(Waypoint.place("ZACPT"))
                .pickupTo(Waypoint.airport("ZAJNB"), TransportMode.ROAD)
                .thenTo(Waypoint.airport("GBLHR"), TransportMode.AIR)
                .deliverTo(Waypoint.place("GBGDD"), TransportMode.ROAD);
        MovementRequest capeTownToGuildfordRequest = MovementRequest.of(capeTownToGuildfordPlan)
                .setCargoTonnes(20.0)
                .setRoadRouteProvider(osrmRoadRouteProvider)
                .setRoadRoutingMode(RoadRoutingMode.REQUIRE_NETWORK);
        printMovementResult(
                "15. Cape Town to Guildford via Johannesburg and Heathrow using an OSRM container",
                TradeRoutes.calculateMovementAsync(capeTownToGuildfordRequest).join());
        return osrmRoadRouteProvider;
    }

    // 18. A road-route cache in front of the OSRM provider from examples 14 and 15. The cache partition and how long
    //     routes are kept are deployment settings, so they come from the environment; run-with-osrm.sh sets both. The
    //     store here is an in-memory DistributedCache, which lasts only for this run; an application adapts Redis, a
    //     SQL table or another shared store.
    private static void printCachedOsrmExample(MovementPlan roadPlan, OsrmRoadRouteProvider osrmRoadRouteProvider) {
        String cachePartition = System.getenv(CACHE_PARTITION_VARIABLE);
        String cacheDays = System.getenv(CACHE_DAYS_VARIABLE);
        if (osrmRoadRouteProvider == null) {
            print(CACHED_OSRM_TITLE, "Skipped: set " + OSRM_URL_VARIABLE + " as for examples 14 and 15.");
            return;
        }
        if (cachePartition == null || cachePartition.isBlank() || cacheDays == null || cacheDays.isBlank()) {
            print(CACHED_OSRM_TITLE, "Skipped: set " + CACHE_PARTITION_VARIABLE + " and " + CACHE_DAYS_VARIABLE
                    + ", or run run-with-osrm.sh, as shown in the README.");
            return;
        }

        int days = parseCacheDays(cacheDays);
        var countedOsrm = new CountingRoadRouteProvider(osrmRoadRouteProvider);
        var cachedOsrm = new CachingRoadRouteProvider(
                countedOsrm,
                new DistributedRoadRouteCache(new InMemoryDistributedCache()),
                new RoadRouteCacheOptions(cachePartition, Duration.ofDays(days)));

        // Gatwick to Heathrow by road, then the same pickup leg ahead of a flight to Johannesburg and a road leg
        // to Cape Town. The second movement's Gatwick to Heathrow leg is served from the cache.
        MovementResult heathrowOnly = TradeRoutes.calculateMovementAsync(MovementRequest.of(roadPlan)
                .setCargoTonnes(20.0)
                .setRoadRouteProvider(cachedOsrm)
                .setRoadRoutingMode(RoadRoutingMode.REQUIRE_NETWORK)).join();
        MovementPlan onToCapeTownPlan = MovementPlan
                .from(Waypoint.place("GBLGW"))
                .pickupTo(Waypoint.airport("GBLHR"), TransportMode.ROAD)
                .thenTo(Waypoint.airport("ZAJNB"), TransportMode.AIR)
                .deliverTo(Waypoint.place("ZACPT"), TransportMode.ROAD);
        MovementResult onToCapeTown = TradeRoutes.calculateMovementAsync(MovementRequest.of(onToCapeTownPlan)
                .setCargoTonnes(20.0)
                .setRoadRouteProvider(cachedOsrm)
                .setRoadRoutingMode(RoadRoutingMode.REQUIRE_NETWORK)).join();

        long roadLegs = Stream.concat(heathrowOnly.legs().stream(), onToCapeTown.legs().stream())
                .filter(leg -> leg.leg().mode() == TransportMode.ROAD)
                .count();
        printMovementResult(CACHED_OSRM_TITLE, onToCapeTown);
        System.out.println("   " + roadLegs + " road legs across the two movements took " + countedOsrm.calls()
                + " OSRM calls; Gatwick to Heathrow was " + n1(heathrowOnly.legs().get(0).length())
                + " km both times, the second from cache partition " + cachePartition + ".");
    }

    // As .NET int.TryParse with NumberStyles.None: ASCII digits only, no sign or spaces, and at least 1.
    private static int parseCacheDays(String cacheDays) {
        IllegalArgumentException invalid = new IllegalArgumentException(
                CACHE_DAYS_VARIABLE + " must be a whole number of days of at least 1. Received: " + cacheDays);
        if (!cacheDays.matches("[0-9]+")) {
            throw invalid;
        }
        int days;
        try {
            days = Integer.parseInt(cacheDays);
        } catch (NumberFormatException e) {
            throw invalid;
        }
        if (days < 1) {
            throw invalid;
        }
        return days;
    }

    private static void printGoogleRoutesExamples(MovementPlan roadPlan) {
        String googleApiKey = System.getenv(GOOGLE_API_KEY_VARIABLE);
        if (googleApiKey == null || googleApiKey.isBlank()) {
            String skippedGoogle = "Skipped: set " + GOOGLE_API_KEY_VARIABLE + " to a Google Maps Platform key with the Routes API, as shown in the README.";
            print("16. Gatwick to Heathrow using the Google Routes API", skippedGoogle);
            print("17. Cape Town to Guildford via Johannesburg and Heathrow using the Google Routes API", skippedGoogle);
            return;
        }

        try (HttpClient googleHttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            var googleRoadRouteProvider = new GoogleRoutesRoadRouteProvider(
                    googleHttpClient,
                    googleApiKey,
                    GoogleRoutesRoadRouteProvider.DEFAULT_TRAVEL_MODE,
                    GoogleRoutesRoadRouteProvider.DEFAULT_MAXIMUM_SNAP_DISTANCE_METERS,
                    null,
                    Duration.ofSeconds(10));
            MovementRequest googleRoadRequest = MovementRequest.of(roadPlan)
                    .setCargoTonnes(20.0)
                    .setRoadRouteProvider(googleRoadRouteProvider)
                    .setRoadRoutingMode(RoadRoutingMode.REQUIRE_NETWORK);
            printMovementResult("16. Gatwick to Heathrow using the Google Routes API", TradeRoutes.calculateMovementAsync(googleRoadRequest).join());

            MovementPlan capeTownToGuildfordPlan = MovementPlan
                    .from(Waypoint.place("ZACPT"))
                    .pickupTo(Waypoint.airport("ZAJNB"), TransportMode.ROAD)
                    .thenTo(Waypoint.airport("GBLHR"), TransportMode.AIR)
                    .deliverTo(Waypoint.place("GBGDD"), TransportMode.ROAD);
            MovementRequest googleCapeTownToGuildfordRequest = MovementRequest.of(capeTownToGuildfordPlan)
                    .setCargoTonnes(20.0)
                    .setRoadRouteProvider(googleRoadRouteProvider)
                    .setRoadRoutingMode(RoadRoutingMode.REQUIRE_NETWORK);
            printMovementResult(
                    "17. Cape Town to Guildford via Johannesburg and Heathrow using the Google Routes API",
                    TradeRoutes.calculateMovementAsync(googleCapeTownToGuildfordRequest).join());
        }
    }

    private static void printMovement(String title, MovementPlan plan, Double tonnes, Double teu) {
        // CO2e per leg uses GLEC well-to-wheel defaults per mode. With a TEU count, sea legs are charged per
        // container (73.4 g per TEU-km) rather than per tonne, so a light box is not under-counted.
        MovementRequest request = MovementRequest.of(plan)
                .setSeaOptions(new TradeRouterOptions().setReturnPassages(true))
                .setCargoTonnes(tonnes)
                .setCargoTeu(teu);
        printMovementResult(title, TradeRoutes.calculateMovement(request));
    }

    private static void printMovementResult(String title, MovementResult movement) {
        System.out.println();
        System.out.println(title);
        System.out.println(movement.toText());
    }

    private static String passageNames(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (String tag : tags) {
            names.add(Passage.getDisplayName(tag));
        }
        return String.join(", ", names);
    }

    private static int positionCount(GeoJsonFeature feature) {
        return feature.geometry() == null ? 0 : feature.geometry().positions().size();
    }

    // Position of a UN/LOCODE from the embedded port list or UN/LOCODE list.
    private static Coordinate at(String code) {
        return TradeRoutes.locate(code).coordinate();
    }

    // .NET's invariant N0 and N1 formats, which break an exact half to even.
    private static String n0(double value) {
        return halfEven("#,##0", value);
    }

    private static String n1(double value) {
        return halfEven("#,##0.0", value);
    }

    private static String halfEven(String pattern, double value) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        return format.format(value);
    }

    private static void print(String title, String detail) {
        System.out.println();
        System.out.println(title);
        System.out.println("   " + detail);
    }

    // Counts the calls that reach the wrapped provider, so example 18 can show how many legs the cache answered.
    private static final class CountingRoadRouteProvider implements RoadRouteProvider {
        private final RoadRouteProvider inner;
        private final AtomicInteger calls = new AtomicInteger();

        CountingRoadRouteProvider(RoadRouteProvider inner) {
            this.inner = inner;
        }

        int calls() {
            return calls.get();
        }

        @Override
        public CompletableFuture<RoadRouteResult> routeAsync(RoadRouteRequest request) {
            calls.incrementAndGet();
            return inner.routeAsync(request);
        }
    }

    // A process-local DistributedCache, standing in for the .NET MemoryDistributedCache. Entries expire at an
    // absolute time and are dropped when read after it.
    private static final class InMemoryDistributedCache implements DistributedCache {
        private record Entry(byte[] value, Instant expiresAt) {
        }

        private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

        @Override
        public CompletableFuture<byte[]> getAsync(String key) {
            Entry entry = entries.get(key);
            if (entry == null) {
                return CompletableFuture.completedFuture(null);
            }
            if (!Instant.now().isBefore(entry.expiresAt())) {
                entries.remove(key, entry);
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.completedFuture(entry.value().clone());
        }

        @Override
        public CompletableFuture<Void> setAsync(String key, byte[] value, Duration timeToLive) {
            entries.put(key, new Entry(value.clone(), Instant.now().plus(timeToLive)));
            return CompletableFuture.completedFuture(null);
        }
    }
}
