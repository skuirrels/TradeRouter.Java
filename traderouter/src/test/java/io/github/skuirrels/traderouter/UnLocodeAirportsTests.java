package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.locations.LocationFunction;
import io.github.skuirrels.traderouter.locations.UnLocode;
import io.github.skuirrels.traderouter.locations.UnLocodeDatabase;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UnLocodeAirportsTests {
    @Test
    void airportsAreTheAirportsWithACoordinateInCodeOrder() {
        UnLocodeDatabase database = new UnLocodeDatabase(List.of(
                new UnLocode("GBMAN", "Manchester", new Coordinate(-2.27, 53.35), Set.of(LocationFunction.AIRPORT, LocationFunction.RAIL_TERMINAL)),
                new UnLocode("GBLHR", "Heathrow Apt/London", new Coordinate(-0.45, 51.47), Set.of(LocationFunction.AIRPORT)),
                new UnLocode("GBFXT", "Felixstowe", new Coordinate(1.35, 51.96), Set.of(LocationFunction.SEA_PORT)),
                new UnLocode("GBXXX", "Unplaced Airport", null, Set.of(LocationFunction.AIRPORT)),
                new UnLocode("GBMAN", "Manchester Airport", new Coordinate(-2.27, 53.36), Set.of(LocationFunction.AIRPORT))));

        assertThat(database.airports()).extracting(UnLocode::code).containsExactly("GBLHR", "GBMAN");
        assertThat(database.airports().get(1).name()).as("a later duplicate replaces an earlier one").isEqualTo("Manchester Airport");
        assertThat(database.countWithCoordinates()).as("the replaced Manchester entry is no longer held").isEqualTo(3);
    }

    @Test
    void airportsOrderCodesWhateverTheirCase() {
        UnLocodeDatabase database = new UnLocodeDatabase(List.of(
                new UnLocode("ZWHRE", "Harare", new Coordinate(31.09, -17.93), Set.of(LocationFunction.AIRPORT)),
                new UnLocode("gbabc", "Lower-case", new Coordinate(-1, 52), Set.of(LocationFunction.AIRPORT))));

        assertThat(database.airports()).extracting(UnLocode::code).containsExactly("gbabc", "ZWHRE");
    }

    @Test
    void airportsListTheEmbeddedAirportsIncludingSupplementedOnes() {
        List<UnLocode> airports = DefaultTradeRouterEngine.getDefault().unLocodes().airports();

        assertThat(airports).as("TradeRouter.Net lists the same airports").hasSize(8_762);
        assertThat(airports).allMatch(airport -> airport.isAirport() && airport.hasCoordinate());
        assertThat(airports).extracting(UnLocode::code).isSortedAccordingTo(Comparator.naturalOrder()).doesNotHaveDuplicates()
                .contains("GBLHR", "USJFK", "CNSHA", "CNNBO")
                .as("Felixstowe is a sea port without an airport").doesNotContain("GBFXT");
    }
}
