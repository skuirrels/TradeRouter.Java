package io.github.skuirrels.traderouter.geojson;

import io.github.skuirrels.traderouter.ports.Port;
import io.github.skuirrels.traderouter.seaareas.SeaAreaTraversal;

import java.util.List;

/**
 * Properties associated with a calculated sea route GeoJSON feature. Nullable values are omitted from the JSON
 * output when null.
 */
public final class TradeRouterProperties {
    private double length;
    private String units = "km";
    private double durationHours;
    private String distanceBasis;
    private Double straightLineLength;
    private String distanceSource;
    private String routingProfile;
    private String routingDataVersion;
    private String durationBasis;
    private String geometryBasis;
    private String distanceWarning;
    private boolean distanceFallback;
    private String locationWarning;
    private Port portOrigin;
    private Port portDest;
    private List<String> traversedPassages;
    private List<SeaAreaTraversal> traversedSeaAreas;
    private List<String> railroads;
    private Integer leg;
    private String mode;
    private String kind;
    private String run;
    private String from;
    private String to;
    private Double portHours;
    private Double operationalAllowanceHours;
    private Double operationalAllowanceFraction;
    private String operationalAllowanceCorridor;
    private Double connectionHours;
    private Double railTerminalHours;
    private Integer railInterchanges;
    private Double railInterchangeHours;
    private Integer borderCrossings;
    private Double borderHours;
    private Double transitHours;
    private Double co2eGramsPerTonneKm;
    private Double co2eKgPerTonne;
    private Double co2eGramsPerTeuKm;
    private Double co2eKg;
    private String co2eBasis;
    private Double cargoKg;
    private Double cargoTeu;
    private String airService;

    /** Total route length in the requested units. JSON: {@code length}. */
    public double getLength() {
        return length;
    }

    /** Sets the length. */
    public TradeRouterProperties setLength(double length) {
        this.length = length;
        return this;
    }

    /** Unit used for the length measurement, for example "km", "naut" or "mi". JSON: {@code units}. */
    public String getUnits() {
        return units;
    }

    /** Sets the unit identifier. */
    public TradeRouterProperties setUnits(String units) {
        this.units = units;
        return this;
    }

    /** Travelling duration in hours, derived according to the request's duration policy. JSON: {@code duration_hours}. */
    public double getDurationHours() {
        return durationHours;
    }

    /** Sets the duration. */
    public TradeRouterProperties setDurationHours(double durationHours) {
        this.durationHours = durationHours;
        return this;
    }

    /**
     * How the distance was obtained, for example "road_network", "rail_network", "supplied", "circuity_estimate"
     * or "great_circle", or null. JSON: {@code distance_basis}.
     */
    public String getDistanceBasis() {
        return distanceBasis;
    }

    /** Sets the distance basis. */
    public TradeRouterProperties setDistanceBasis(String distanceBasis) {
        this.distanceBasis = distanceBasis;
        return this;
    }

    /**
     * Great-circle lower bound in the requested units when a road distance was supplied, routed or estimated, or
     * a rail leg was supplied or routed on the rail network, or null. JSON: {@code straight_line_length}.
     */
    public Double getStraightLineLength() {
        return straightLineLength;
    }

    /** Sets the straight-line length. */
    public TradeRouterProperties setStraightLineLength(Double straightLineLength) {
        this.straightLineLength = straightLineLength;
        return this;
    }

    /**
     * Provider, estimator or caller provenance for the distance, or null. JSON: {@code distance_source}.
     */
    public String getDistanceSource() {
        return distanceSource;
    }

    /** Sets the distance source. */
    public TradeRouterProperties setDistanceSource(String distanceSource) {
        this.distanceSource = distanceSource;
        return this;
    }

    /**
     * Routing profile used for a road-network result, or null. JSON: {@code routing_profile}.
     */
    public String getRoutingProfile() {
        return routingProfile;
    }

    /** Sets the routing profile. */
    public TradeRouterProperties setRoutingProfile(String routingProfile) {
        this.routingProfile = routingProfile;
        return this;
    }

    /**
     * Version identifier configured for the road-network dataset, or null. JSON: {@code routing_data_version}.
     */
    public String getRoutingDataVersion() {
        return routingDataVersion;
    }

    /** Sets the routing data version. */
    public TradeRouterProperties setRoutingDataVersion(String routingDataVersion) {
        this.routingDataVersion = routingDataVersion;
        return this;
    }

    /**
     * How travelling duration was derived, such as "provider" or "assumed_speed", or null.
     * JSON: {@code duration_basis}.
     */
    public String getDurationBasis() {
        return durationBasis;
    }

    /** Sets the duration basis. */
    public TradeRouterProperties setDurationBasis(String durationBasis) {
        this.durationBasis = durationBasis;
        return this;
    }

    /**
     * How the emitted geometry was obtained, such as "road_network", "rail_network" or "great_circle", or null.
     * JSON: {@code geometry_basis}.
     */
    public String getGeometryBasis() {
        return geometryBasis;
    }

    /** Sets the geometry basis. */
    public TradeRouterProperties setGeometryBasis(String geometryBasis) {
        this.geometryBasis = geometryBasis;
        return this;
    }

    /**
     * Warning attached to an estimated road distance, a provider fallback, a rail leg left at great-circle
     * distance, or a sea route whose origin or destination lies further than
     * {@link io.github.skuirrels.traderouter.TradeRouterOptions#getNetworkAccessWarningKm()} from the maritime
     * network, or null.
     * JSON: {@code distance_warning}.
     */
    public String getDistanceWarning() {
        return distanceWarning;
    }

    /** Sets the distance warning. */
    public TradeRouterProperties setDistanceWarning(String distanceWarning) {
        this.distanceWarning = distanceWarning;
        return this;
    }

    /**
     * Whether {@link #getDistanceWarning()} reports a fallback: a road-route provider returned
     * {@code UNAVAILABLE} or {@code OUTSIDE_COVERAGE} and the leg was estimated, or a rail leg the rail network
     * could not route was left at great-circle distance. {@code MovementResult.toText()} prints these warnings.
     * Not serialised.
     */
    public boolean isDistanceFallback() {
        return distanceFallback;
    }

    /** Sets whether the distance warning reports a fallback. Not serialised. */
    public TradeRouterProperties setDistanceFallback(boolean distanceFallback) {
        this.distanceFallback = distanceFallback;
        return this;
    }

    /**
     * Warning about a leg's start or end position: coordinates given with a code that lie far from the code's
     * listed position, or a (0, 0) placeholder, which is replaced by the code's own position when there is a code.
     * Null when there is nothing to report. JSON: {@code location_warning}.
     */
    public String getLocationWarning() {
        return locationWarning;
    }

    /** Sets the location warning. */
    public TradeRouterProperties setLocationWarning(String locationWarning) {
        this.locationWarning = locationWarning;
        return this;
    }

    /** Origin port details when ports are included, or null. JSON: {@code port_origin}. */
    public Port getPortOrigin() {
        return portOrigin;
    }

    /** Sets the origin port. */
    public TradeRouterProperties setPortOrigin(Port portOrigin) {
        this.portOrigin = portOrigin;
        return this;
    }

    /** Destination port details when ports are included, or null. JSON: {@code port_dest}. */
    public Port getPortDest() {
        return portDest;
    }

    /** Sets the destination port. */
    public TradeRouterProperties setPortDest(Port portDest) {
        this.portDest = portDest;
        return this;
    }

    /** Passages, straits or canals traversed along the route, or null. JSON: {@code traversed_passages}. */
    public List<String> getTraversedPassages() {
        return traversedPassages;
    }

    /** Sets the traversed passages. */
    public TradeRouterProperties setTraversedPassages(List<String> traversedPassages) {
        this.traversedPassages = traversedPassages;
        return this;
    }

    /**
     * Named sea areas the route passes through, in the order it enters them, with where it enters and leaves each
     * in kilometres from the start of the route, or null. Water outside every listed area is not reported.
     * JSON: {@code traversed_sea_areas}.
     */
    public List<SeaAreaTraversal> getTraversedSeaAreas() {
        return traversedSeaAreas;
    }

    /** Sets the traversed sea areas. */
    public TradeRouterProperties setTraversedSeaAreas(List<SeaAreaTraversal> traversedSeaAreas) {
        this.traversedSeaAreas = traversedSeaAreas;
        return this;
    }

    /**
     * Reporting marks of the railroads owning the track of a rail leg routed on the rail network, in route order,
     * such as "BNSF" or "UP", or null. Trackage rights let other railroads run over it too. JSON: {@code railroads}.
     */
    public List<String> getRailroads() {
        return railroads;
    }

    /** Sets the railroads. */
    public TradeRouterProperties setRailroads(List<String> railroads) {
        this.railroads = railroads;
        return this;
    }

    /** 1-based leg number when the feature is part of a multi-leg movement, or null. JSON: {@code leg}. */
    public Integer getLeg() {
        return leg;
    }

    /** Sets the leg number. */
    public TradeRouterProperties setLeg(Integer leg) {
        this.leg = leg;
        return this;
    }

    /** Transport mode of the leg: "sea", "road", "rail" or "air", or null. JSON: {@code mode}. */
    public String getMode() {
        return mode;
    }

    /** Sets the mode. */
    public TradeRouterProperties setMode(String mode) {
        this.mode = mode;
        return this;
    }

    /** Role of the leg: "main", "pickup" or "delivery", or null. JSON: {@code kind}. */
    public String getKind() {
        return kind;
    }

    /** Sets the kind. */
    public TradeRouterProperties setKind(String kind) {
        this.kind = kind;
        return this;
    }

    /**
     * Name of the pickup or delivery run the leg belongs to, when the movement names its runs, or null. Movement legs
     * only. JSON: {@code run}.
     */
    public String getRun() {
        return run;
    }

    /** Sets the run name. */
    public TradeRouterProperties setRun(String run) {
        this.run = run;
        return this;
    }

    /** Code or name of the leg's start location, or null. JSON: {@code from}. */
    public String getFrom() {
        return from;
    }

    /** Sets the start label. */
    public TradeRouterProperties setFrom(String from) {
        this.from = from;
        return this;
    }

    /** Code or name of the leg's end location, or null. JSON: {@code to}. */
    public String getTo() {
        return to;
    }

    /** Sets the end label. */
    public TradeRouterProperties setTo(String to) {
        this.to = to;
        return this;
    }

    /**
     * Port time for the leg in hours: dwell at each end of a sea leg, zero for other modes. Movement legs only.
     * JSON: {@code port_hours}.
     */
    public Double getPortHours() {
        return portHours;
    }

    /** Sets the port hours. */
    public TradeRouterProperties setPortHours(Double portHours) {
        this.portHours = portHours;
        return this;
    }

    /** Sea-service operational allowance in hours. Zero for non-sea movement legs. JSON: {@code operational_allowance_hours}. */
    public Double getOperationalAllowanceHours() {
        return operationalAllowanceHours;
    }

    /** Sets the operational allowance hours. */
    public TradeRouterProperties setOperationalAllowanceHours(Double operationalAllowanceHours) {
        this.operationalAllowanceHours = operationalAllowanceHours;
        return this;
    }

    /**
     * Fraction of sea travelling time added as the operational allowance for this leg. Chosen from the corridor
     * table unless the request sets its own fraction. Sea movement legs only. JSON: {@code operational_allowance_fraction}.
     */
    public Double getOperationalAllowanceFraction() {
        return operationalAllowanceFraction;
    }

    /** Sets the operational allowance fraction. */
    public TradeRouterProperties setOperationalAllowanceFraction(Double operationalAllowanceFraction) {
        this.operationalAllowanceFraction = operationalAllowanceFraction;
        return this;
    }

    /**
     * Trade corridor the operational allowance was taken from, for example "asia-north-europe" or
     * "transpacific"; "override" when the request set its own fraction. Sea movement legs only.
     * JSON: {@code operational_allowance_corridor}.
     */
    public String getOperationalAllowanceCorridor() {
        return operationalAllowanceCorridor;
    }

    /** Sets the operational allowance corridor. */
    public TradeRouterProperties setOperationalAllowanceCorridor(String operationalAllowanceCorridor) {
        this.operationalAllowanceCorridor = operationalAllowanceCorridor;
        return this;
    }

    /** Transshipment connection time before the leg in hours. Movement legs only. JSON: {@code connection_hours}. */
    public Double getConnectionHours() {
        return connectionHours;
    }

    /** Sets the connection hours. */
    public TradeRouterProperties setConnectionHours(Double connectionHours) {
        this.connectionHours = connectionHours;
        return this;
    }

    /**
     * Rail terminal time for the leg in hours: the request's origin and destination terminal dwell. Rail movement
     * legs only. JSON: {@code rail_terminal_hours}.
     */
    public Double getRailTerminalHours() {
        return railTerminalHours;
    }

    /** Sets the rail terminal hours. */
    public TradeRouterProperties setRailTerminalHours(Double railTerminalHours) {
        this.railTerminalHours = railTerminalHours;
        return this;
    }

    /**
     * Changes from one Class I railroad to another along a rail leg routed on the rail network. Other track owners
     * are skipped; see {@code RailServiceAllowance.CLASS_I_RAILROADS}. JSON: {@code rail_interchanges}.
     */
    public Integer getRailInterchanges() {
        return railInterchanges;
    }

    /** Sets the rail interchange count. */
    public TradeRouterProperties setRailInterchanges(Integer railInterchanges) {
        this.railInterchanges = railInterchanges;
        return this;
    }

    /**
     * Interchange time for the leg in hours: the interchange count times the request's hours per interchange. Rail
     * movement legs only. JSON: {@code rail_interchange_hours}.
     */
    public Double getRailInterchangeHours() {
        return railInterchangeHours;
    }

    /** Sets the rail interchange hours. */
    public TradeRouterProperties setRailInterchangeHours(Double railInterchangeHours) {
        this.railInterchangeHours = railInterchangeHours;
        return this;
    }

    /**
     * Crossings of the US–Canada or US–Mexico border, counted from the countries of the leg's ends. Rail movement
     * legs only. JSON: {@code border_crossings}.
     */
    public Integer getBorderCrossings() {
        return borderCrossings;
    }

    /** Sets the border crossing count. */
    public TradeRouterProperties setBorderCrossings(Integer borderCrossings) {
        this.borderCrossings = borderCrossings;
        return this;
    }

    /**
     * Border time for the leg in hours: the crossing count times the request's hours per crossing. Rail movement
     * legs only. JSON: {@code border_hours}.
     */
    public Double getBorderHours() {
        return borderHours;
    }

    /** Sets the border hours. */
    public TradeRouterProperties setBorderHours(Double borderHours) {
        this.borderHours = borderHours;
        return this;
    }

    /**
     * Modelled minimum time for the leg in hours: travel, operational allowance, port handling, connection time
     * and, on rail legs, terminal, interchange and border time. This is not a carrier-scheduled or guaranteed
     * transit time. Movement legs only. JSON: {@code transit_hours}.
     */
    public Double getTransitHours() {
        return transitHours;
    }

    /** Sets the transit hours. */
    public TradeRouterProperties setTransitHours(Double transitHours) {
        this.transitHours = transitHours;
        return this;
    }

    /** Well-to-wheel CO2e intensity applied to the leg, in grams per tonne-kilometre. JSON: {@code co2e_g_per_tonne_km}. */
    public Double getCo2eGramsPerTonneKm() {
        return co2eGramsPerTonneKm;
    }

    /** Sets the CO2e intensity. */
    public TradeRouterProperties setCo2eGramsPerTonneKm(Double co2eGramsPerTonneKm) {
        this.co2eGramsPerTonneKm = co2eGramsPerTonneKm;
        return this;
    }

    /** CO2e for the leg per tonne of cargo, in kilograms. JSON: {@code co2e_kg_per_tonne}. */
    public Double getCo2eKgPerTonne() {
        return co2eKgPerTonne;
    }

    /** Sets the CO2e per tonne. */
    public TradeRouterProperties setCo2eKgPerTonne(Double co2eKgPerTonne) {
        this.co2eKgPerTonne = co2eKgPerTonne;
        return this;
    }

    /**
     * CO2e rate per container, in grams per TEU-kilometre, present on sea, road and rail legs when the movement states a
     * TEU count. On sea it is the per-container intensity. On road and rail it is {@link #getCo2eGramsPerTonneKm()}
     * times the tonnes charged per TEU, the greater of the stated weight per TEU and
     * {@link io.github.skuirrels.traderouter.movements.EmissionFactors#getAverageTonnesPerTeu()} (10 t by default): 1,250
     * for road at the default 125 g per tonne-km and 10 t. On each of these legs {@link #getCo2eKg()} is this rate times the TEU count times the
     * leg length in kilometres, divided by 1,000. Air legs are not charged per container and leave it out.
     * JSON: {@code co2e_g_per_teu_km}.
     */
    public Double getCo2eGramsPerTeuKm() {
        return co2eGramsPerTeuKm;
    }

    /** Sets the CO2e rate per TEU-km. */
    public TradeRouterProperties setCo2eGramsPerTeuKm(Double co2eGramsPerTeuKm) {
        this.co2eGramsPerTeuKm = co2eGramsPerTeuKm;
        return this;
    }

    /** CO2e for the leg in kilograms, when the movement states a cargo weight or TEU count. JSON: {@code co2e_kg}. */
    public Double getCo2eKg() {
        return co2eKg;
    }

    /** Sets the CO2e in kilograms. */
    public TradeRouterProperties setCo2eKg(Double co2eKg) {
        this.co2eKg = co2eKg;
        return this;
    }

    /**
     * How {@link #getCo2eKg()} was derived: "tonnes", "teu", or "teu_average_weight" when the leg was charged at the
     * GLEC average of 10 t per TEU (no weight given, or a road or rail leg whose stated weight is below that average).
     * "even_split" marks a pickup or delivery leg whose load includes an equal share of the movement's weight, given
     * to stops that state none. JSON: {@code co2e_basis}.
     */
    public String getCo2eBasis() {
        return co2eBasis;
    }

    /** Sets the CO2e basis. */
    public TradeRouterProperties setCo2eBasis(String co2eBasis) {
        this.co2eBasis = co2eBasis;
        return this;
    }

    /**
     * Load the leg was charged on, in kilograms, when it was worked out from the stops of a pickup or delivery run
     * rather than taken from the movement, or null. Movement legs only. JSON: {@code cargo_kg}.
     */
    public Double getCargoKg() {
        return cargoKg;
    }

    /** Sets the run load in kilograms. */
    public TradeRouterProperties setCargoKg(Double cargoKg) {
        this.cargoKg = cargoKg;
        return this;
    }

    /**
     * Containers the leg was charged on, in TEU, when worked out from the stops of a pickup or delivery run, or null.
     * Movement legs only. JSON: {@code cargo_teu}.
     */
    public Double getCargoTeu() {
        return cargoTeu;
    }

    /** Sets the run load in TEU. */
    public TradeRouterProperties setCargoTeu(Double cargoTeu) {
        this.cargoTeu = cargoTeu;
        return this;
    }

    /**
     * For an air leg, the service its emission intensity was taken for: "freighter", "belly" or "unknown".
     * JSON: {@code air_service}.
     */
    public String getAirService() {
        return airService;
    }

    /** Sets the air service. */
    public TradeRouterProperties setAirService(String airService) {
        this.airService = airService;
        return this;
    }
}
