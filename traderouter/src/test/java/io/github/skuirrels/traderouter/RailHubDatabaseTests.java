package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.locations.RailHub;
import io.github.skuirrels.traderouter.locations.RailHubDatabase;
import io.github.skuirrels.traderouter.locations.UnLocodeDatabase;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RailHubDatabaseTests {
    private static RailHub hub(String id, String code, double lon, double lat, String name) {
        return new RailHub(id, name, "US", code, null, null, null, new Coordinate(lon, lat));
    }

    private static RailHub hub(String id, String code, double lon, double lat) {
        return hub(id, code, lon, lat, "Terminal");
    }

    @Test
    void allKeepsTheOrderGivenWithALaterDuplicateInItsPlace() {
        RailHubDatabase database = new RailHubDatabase(List.of(
                hub("ntad-2", "USCHI", -87.70, 41.82, "Corwith"),
                hub("ntad-10", "USLAX", -118.22, 33.80),
                hub("NTAD-2", "USCHI", -87.71, 41.83, "Corwith, moved")));

        assertThat(database.all()).extracting(RailHub::id).containsExactly("NTAD-2", "ntad-10");
        assertThat(database.count()).isEqualTo(2);
        assertThat(database.getById(" ntad-2 ").name()).isEqualTo("Corwith, moved");
        assertThat(database.getById("ntad-3")).isNull();
        assertThatThrownBy(() -> database.all().add(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void getByCodeListsEveryHubServingTheCity() {
        RailHubDatabase database = new RailHubDatabase(List.of(
                hub("ntad-1", "USCHI", -87.70, 41.82),
                hub("ntad-2", null, -90.0, 35.0),
                hub("ntad-3", "uschi", -87.87, 41.75)));

        assertThat(database.getByCode(" USCHI ")).extracting(RailHub::id).containsExactly("ntad-1", "ntad-3");
        assertThat(database.getByCode("USLAX")).isEmpty();
    }

    @Test
    void findNearestRailHubReturnsTheClosestOrTheFirstAtASharedPosition() {
        RailHubDatabase database = new RailHubDatabase(List.of(
                hub("ntad-5", "USCHI", -87.70, 41.82),
                hub("ntad-6", "USCHI", -87.70, 41.82),
                hub("ntad-7", "USLAX", -118.22, 33.80)));

        assertThat(database.findNearestRailHub(new Coordinate(-87.6, 41.9)).id()).isEqualTo("ntad-5");
        assertThat(database.findNearestRailHub(new Coordinate(-118.0, 34.0)).id()).isEqualTo("ntad-7");
        assertThat(new RailHubDatabase(List.of()).findNearestRailHub(new Coordinate(0, 0))).isNull();
    }

    @Test
    void engineListsTheEmbeddedUsTerminals() {
        RailHubDatabase hubs = DefaultTradeRouterEngine.getDefault().railHubs();

        assertThat(hubs.count()).as("TradeRouter.Net lists the same rail hubs").isEqualTo(241);
        assertThat(hubs.all()).allMatch(hub -> hub.country().equals("US") && hub.code() != null && hub.id().startsWith("ntad-"));
        assertThat(hubs.all()).extracting(RailHub::id).doesNotHaveDuplicates();
        assertThat(hubs.getByCode("USCHI")).extracting(RailHub::name).contains("Chicago, IL - Corwith");
        assertThat(hubs.getById("ntad-93").railroads()).isEqualTo("BNSF");
        assertThat(hubs.findNearestRailHub(new Coordinate(-87.709, 41.820)).id()).isEqualTo("ntad-93");
    }

    @Test
    void engineGivesEachHubTheCodeOfItsCityNotOfItsAirport() {
        RailHubDatabase hubs = DefaultTradeRouterEngine.getDefault().railHubs();
        UnLocodeDatabase unLocodes = DefaultTradeRouterEngine.getDefault().unLocodes();

        for (RailHub hub : hubs.all()) {
            assertThat(unLocodes.getByCode(hub.code()).name()).as(hub.id()).doesNotContainPattern("(?i)\\b(apt|airport)\\b");
        }
        assertThat(hubs.getById("ntad-224").code()).as("NTAD's St. Paul is UNECE's Saint Paul, not South Saint Paul").isEqualTo("USSTP");
        assertThat(hubs.getById("ntad-127").code()).as("UNECE's Port Elizabeth, NJ is a town 168 km south of the Elizabeth Marine Terminal").isEqualTo("USEWR");
    }
}
