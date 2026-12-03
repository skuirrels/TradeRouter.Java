package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.locations.AirportDatabase;
import io.github.skuirrels.traderouter.locations.LocationFunction;
import io.github.skuirrels.traderouter.locations.UnLocode;
import io.github.skuirrels.traderouter.locations.UnLocodeDatabase;
import io.github.skuirrels.traderouter.ports.PortDatabase;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AirportDatabaseTests {
    private static UnLocode entry(String code, String name, Coordinate coordinate, LocationFunction... functions) {
        return new UnLocode(code, name, coordinate, Set.of(functions));
    }

    @Test
    void allKeepsTheAirportsWithACoordinateInCodeOrder() {
        AirportDatabase database = new AirportDatabase(List.of(
                entry("GBMAN", "Manchester", new Coordinate(-2.27, 53.35), LocationFunction.AIRPORT, LocationFunction.RAIL_TERMINAL),
                entry("GBLHR", "Heathrow Apt/London", new Coordinate(-0.45, 51.47), LocationFunction.AIRPORT),
                entry("GBFXT", "Felixstowe", new Coordinate(1.35, 51.96), LocationFunction.SEA_PORT),
                entry("GBXXX", "Unplaced Airport", null, LocationFunction.AIRPORT),
                entry("GBMAN", "Manchester Airport", new Coordinate(-2.27, 53.36), LocationFunction.AIRPORT),
                entry("gbabc", "Lower-case", new Coordinate(-1, 52), LocationFunction.AIRPORT)));

        assertThat(database.all()).extracting(UnLocode::code).containsExactly("gbabc", "GBLHR", "GBMAN");
        assertThat(database.count()).isEqualTo(3);
        assertThat(database.getByCode(" gbman ").name()).as("a later duplicate replaces an earlier one").isEqualTo("Manchester Airport");
        assertThat(database.getByCode("GBFXT")).as("Felixstowe is not an airport").isNull();
        assertThatThrownBy(() -> database.all().add(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void constructorDropsAnAirportThatALaterDuplicateIsNot() {
        AirportDatabase database = new AirportDatabase(List.of(
                entry("GBMAN", "Manchester Airport", new Coordinate(-2.27, 53.36), LocationFunction.AIRPORT),
                entry("GBMAN", "Manchester", new Coordinate(-2.27, 53.35), LocationFunction.RAIL_TERMINAL)));

        assertThat(database.count()).isZero();
        assertThat(database.findNearestAirport(new Coordinate(-2.27, 53.36))).isNull();
    }

    @Test
    void findNearestAirportReturnsTheClosest() {
        AirportDatabase database = new AirportDatabase(List.of(
                entry("GBMAN", "Manchester Airport", new Coordinate(-2.27, 53.36), LocationFunction.AIRPORT),
                entry("GBLHR", "Heathrow Apt/London", new Coordinate(-0.45, 51.47), LocationFunction.AIRPORT)));

        assertThat(database.findNearestAirport(new Coordinate(-0.13, 51.51)).code()).isEqualTo("GBLHR");
        assertThat(database.findNearestAirport(new Coordinate(-2.24, 53.48)).code()).isEqualTo("GBMAN");
    }

    @Test
    void findNearestAirportTakesTheLowestCodeAtASharedPosition() {
        Coordinate shared = new Coordinate(-88.45, 17.54);
        AirportDatabase database = new AirportDatabase(List.of(
                entry("BZTZA", "Belize City Municipal", shared, LocationFunction.AIRPORT),
                entry("BZZZZ", "Further", new Coordinate(-88.0, 17.0), LocationFunction.AIRPORT),
                entry("BZINB", "Independence", shared, LocationFunction.AIRPORT)));

        assertThat(database.findNearestAirport(shared).code()).isEqualTo("BZINB");
        assertThat(database.findNearestAirport(new Coordinate(-88.46, 17.55)).code()).isEqualTo("BZINB");
    }

    @Test
    void engineListsTheEmbeddedAirportsIncludingSupplementedOnes() {
        AirportDatabase airports = DefaultTradeRouterEngine.getDefault().airports();

        assertThat(airports.count()).as("TradeRouter.Net lists the same airports").isEqualTo(8_762);
        assertThat(airports.all()).allMatch(airport -> airport.isAirport() && airport.hasCoordinate());
        assertThat(airports.all()).extracting(UnLocode::code).isSortedAccordingTo(Comparator.naturalOrder()).doesNotHaveDuplicates()
                .contains("GBLHR", "USJFK", "CNSHA", "CNNBO")
                .as("Felixstowe is a sea port without an airport").doesNotContain("GBFXT");
        assertThat(airports.findNearestAirport(new Coordinate(-0.4543, 51.4700)).code()).isEqualTo("GBLHR");
    }

    @Test
    void engineFindsEachAirportOrTheLowestCodeAtItsPosition() {
        AirportDatabase airports = DefaultTradeRouterEngine.getDefault().airports();
        Map<Coordinate, String> lowestAtPosition = new HashMap<>();
        for (UnLocode airport : airports.all()) {
            lowestAtPosition.putIfAbsent(airport.coordinate(), airport.code());
        }

        for (UnLocode airport : airports.all()) {
            assertThat(airports.findNearestAirport(airport.coordinate()).code()).as(airport.code())
                    .isEqualTo(lowestAtPosition.get(airport.coordinate()));
        }
        assertThat(lowestAtPosition).as("some embedded airports share a position").hasSizeLessThan(airports.count());
    }

    @Test
    void unLocodeDatabaseCountsOnlyTheEntriesItHolds() {
        UnLocodeDatabase database = new UnLocodeDatabase(List.of(
                entry("GBMAN", "Manchester", new Coordinate(-2.27, 53.35), LocationFunction.AIRPORT),
                entry("GBMAN", "Manchester Airport", new Coordinate(-2.27, 53.36), LocationFunction.AIRPORT)));

        assertThat(database.countWithCoordinates()).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("deprecation")
    void portDatabaseAllListsEveryPortRecordAsPortsDoes() {
        PortDatabase ports = DefaultTradeRouterEngine.getDefault().ports();

        assertThat(ports.all()).hasSize(ports.count()).isSameAs(ports.ports());
    }
}
