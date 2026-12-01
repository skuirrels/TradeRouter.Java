package io.github.skuirrels.traderouter.movements;

import java.util.Objects;

/**
 * One leg of a movement: from one location to another by one transport mode.
 */
public final class MovementLeg {
    private final Location from;
    private final Location to;
    private final TransportMode mode;
    private final LegKind kind;
    private final WaypointKind fromKind;
    private final WaypointKind toKind;
    private final AirCargoService airService;
    private final String run;
    private final Double stopKg;
    private final Double stopTeu;

    /** Creates a main-carriage leg with unspecified waypoint kinds. */
    public MovementLeg(Location from, Location to, TransportMode mode) {
        this(from, to, mode, LegKind.MAIN, WaypointKind.UNSPECIFIED, WaypointKind.UNSPECIFIED);
    }

    /** Creates a leg of the given kind with unspecified waypoint kinds. */
    public MovementLeg(Location from, Location to, TransportMode mode, LegKind kind) {
        this(from, to, mode, kind, WaypointKind.UNSPECIFIED, WaypointKind.UNSPECIFIED);
    }

    /** Creates a leg whose air service, if it is an air leg, is unknown. */
    public MovementLeg(
            Location from,
            Location to,
            TransportMode mode,
            LegKind kind,
            WaypointKind fromKind,
            WaypointKind toKind) {
        this(from, to, mode, kind, fromKind, toKind, AirCargoService.UNKNOWN);
    }

    /** Creates a leg. */
    public MovementLeg(
            Location from,
            Location to,
            TransportMode mode,
            LegKind kind,
            WaypointKind fromKind,
            WaypointKind toKind,
            AirCargoService airService) {
        this(from, to, mode, kind, fromKind, toKind, airService, null, null, null);
    }

    private MovementLeg(
            Location from,
            Location to,
            TransportMode mode,
            LegKind kind,
            WaypointKind fromKind,
            WaypointKind toKind,
            AirCargoService airService,
            String run,
            Double stopKg,
            Double stopTeu) {
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.fromKind = Objects.requireNonNull(fromKind, "fromKind");
        this.toKind = Objects.requireNonNull(toKind, "toKind");
        this.airService = Objects.requireNonNull(airService, "airService");
        this.run = run;
        this.stopKg = stopKg;
        this.stopTeu = stopTeu;
    }

    /** Convenience constructor from two location codes. */
    public MovementLeg(String fromCode, String toCode, TransportMode mode) {
        this(Location.fromCode(fromCode), Location.fromCode(toCode), mode);
    }

    /** Convenience constructor from two location codes and a kind. */
    public MovementLeg(String fromCode, String toCode, TransportMode mode, LegKind kind) {
        this(Location.fromCode(fromCode), Location.fromCode(toCode), mode, kind);
    }

    /** Convenience constructor from two location codes with waypoint kinds. */
    public MovementLeg(
            String fromCode,
            String toCode,
            TransportMode mode,
            LegKind kind,
            WaypointKind fromKind,
            WaypointKind toKind) {
        this(Location.fromCode(fromCode), Location.fromCode(toCode), mode, kind, fromKind, toKind);
    }

    /** Convenience constructor from two location codes with waypoint kinds and an air service. */
    public MovementLeg(
            String fromCode,
            String toCode,
            TransportMode mode,
            LegKind kind,
            WaypointKind fromKind,
            WaypointKind toKind,
            AirCargoService airService) {
        this(Location.fromCode(fromCode), Location.fromCode(toCode), mode, kind, fromKind, toKind, airService);
    }

    /** Start of the leg. */
    public Location from() {
        return from;
    }

    /** End of the leg. */
    public Location to() {
        return to;
    }

    /** Transport mode used for the leg. */
    public TransportMode mode() {
        return mode;
    }

    /** Role of the leg within the movement. */
    public LegKind kind() {
        return kind;
    }

    /** Declared semantic type of the start point. */
    public WaypointKind fromKind() {
        return fromKind;
    }

    /** Declared semantic type of the end point. */
    public WaypointKind toKind() {
        return toKind;
    }

    /** For an air leg, whether the cargo flies on a freighter or as belly freight; other modes ignore it. */
    public AirCargoService airService() {
        return airService;
    }

    /**
     * Name of the pickup or delivery run the leg belongs to, or null: one truck, or other vehicle, making one or more
     * stops. Pickup legs that share a run form one chain, such as a milk run collecting at several places; pickup runs
     * with different names each end where main carriage starts. Delivery runs mirror this, each starting where main
     * carriage ends. Legs without a name form a single run, as a single pickup or delivery always has. Main-carriage
     * legs cannot belong to a run. Names are compared exactly, case included.
     */
    public String run() {
        return run;
    }

    /**
     * Cargo weight in kilograms handled at this leg's stop, or null: collected at {@link #from()} on a pickup leg, or
     * dropped at {@link #to()} on a delivery leg. The load on each leg of a run is worked out from its stops, so it
     * grows along a milk run and shrinks along a multi-drop. Stops without a weight share whatever is left of the
     * movement's total weight equally. Main-carriage legs take their cargo from the movement and cannot set it.
     */
    public Double stopKg() {
        return stopKg;
    }

    /**
     * Container count in TEU handled at this leg's stop, for a full-container pickup or drop, or null. Works like
     * {@link #stopKg()}, except that a stop without one carries no containers: the movement's TEU count is not shared
     * across stops, because collections and drops are usually loose cargo.
     */
    public Double stopTeu() {
        return stopTeu;
    }

    /**
     * Returns a copy of this leg that belongs to the named run; see {@link #run()}. Null removes the name. The name is
     * checked when the movement is validated.
     */
    public MovementLeg withRun(String run) {
        return new MovementLeg(from, to, mode, kind, fromKind, toKind, airService, run, stopKg, stopTeu);
    }

    /**
     * Returns a copy of this leg with the cargo weight handled at its stop; see {@link #stopKg()}. Null removes it.
     * The value is checked when the movement is validated.
     */
    public MovementLeg withStopKg(Double stopKg) {
        return new MovementLeg(from, to, mode, kind, fromKind, toKind, airService, run, stopKg, stopTeu);
    }

    /**
     * Returns a copy of this leg with the containers handled at its stop; see {@link #stopTeu()}. Null removes it.
     * The value is checked when the movement is validated.
     */
    public MovementLeg withStopTeu(Double stopTeu) {
        return new MovementLeg(from, to, mode, kind, fromKind, toKind, airService, run, stopKg, stopTeu);
    }

    @Override
    public String toString() {
        return run == null
                ? kind.displayName() + " " + from + " to " + to + " " + mode.displayName()
                : kind.displayName() + "[" + run + "] " + from + " to " + to + " " + mode.displayName();
    }
}
