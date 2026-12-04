package io.github.skuirrels.traderouter;

import io.github.skuirrels.traderouter.common.Coordinate;
import io.github.skuirrels.traderouter.common.Haversine;
import io.github.skuirrels.traderouter.locations.LocationFunction;
import io.github.skuirrels.traderouter.locations.UnLocode;
import io.github.skuirrels.traderouter.movements.MovementPlan;
import io.github.skuirrels.traderouter.movements.MovementResult;
import io.github.skuirrels.traderouter.movements.ResolvedLocation;
import io.github.skuirrels.traderouter.movements.TransportMode;
import io.github.skuirrels.traderouter.movements.Waypoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class AirportCoordinateCorrectionTests {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String RESOURCE_ROOT = "/io/github/skuirrels/traderouter/data/";
    private static final String MARKER = "OurAirports ";

    private record Row(String code, String source) {
    }

    private static List<Row> loadCorrectionRows() throws IOException {
        List<Row> rows = new ArrayList<>();
        try (InputStream raw = TradeRouterEngine.class.getResourceAsStream(RESOURCE_ROOT + "unlocode-supplement.json.gz")) {
            if (raw == null) {
                throw new IllegalStateException("unlocode-supplement.json.gz is not embedded.");
            }
            try (InputStream gzip = new GZIPInputStream(raw)) {
                for (JsonNode item : JSON.readTree(gzip)) {
                    String source = item.get("source").asString();
                    // Kocaeli (TRKCO) also cites OurAirports, but fills a code UNECE left without a position.
                    if (source.startsWith(MARKER) && source.contains("; UNECE records ")) {
                        rows.add(new Row(item.get("code").asString(), source));
                    }
                }
            }
        }
        return rows;
    }

    @Test
    void rowsCiteTheAirportAndThePositionTheyReplace() throws IOException {
        List<Row> rows = loadCorrectionRows();

        assertThat(rows).hasSize(13);
        for (Row row : rows) {
            assertThat(row.source())
                    .as("%s must cite its airport", row.code())
                    .containsPattern("^OurAirports \\S+ .+, IATA [A-Z]{3}; UNECE records .+; ");
            assertThat(row.source())
                    .as("%s must name the position it replaces", row.code())
                    .containsPattern("replaces (UNECE|GeoNames \\(geonameId \\d+\\) at) -?\\d+\\.\\d{5},-?\\d+\\.\\d{5}");
            UnLocode entry = DefaultTradeRouterEngine.getDefault().unLocodes().getByCode(row.code());
            assertThat(entry).as("%s must be a UN/LOCODE", row.code()).isNotNull();
            assertThat(entry.functions())
                    .as("%s must be an airport", row.code())
                    .contains(LocationFunction.AIRPORT);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "CVBVC, -22.89, 16.14",   // Boa Vista, Cape Verde; UNECE placed it at Boa Vista, Brazil.
            "CNWAA, 106.80, 39.79",   // Wuhai, IATA WUA; UNECE placed it 1,404 km south-east.
            "CNTEN, 109.31, 27.88",   // Tongren Fenghuang, Guizhou; UNECE placed it at Tongren, Qinghai.
            "CNAKU, 80.29, 41.26",    // Aksu Hongqipo.
            "CNGOQ, 94.79, 36.40",    // Golmud.
            "BOVVI, -63.14, -17.64",  // Viru Viru, Santa Cruz.
            "MXLTO, -111.35, 25.99",  // Loreto, Baja California Sur.
            "COPPN, -76.61, 2.45",    // Popayan.
            "PHCYZ, 121.75, 16.93",   // Cauayan, Isabela; GeoNames linked Cauayan, Negros Occidental.
            "JPSHI, 125.14, 24.83",   // Shimojishima.
            "SAELQ, 43.77, 26.30",    // Gassim, Prince Naif bin Abdulaziz.
            "TZJRO, 37.07, -3.43",    // Kilimanjaro International.
            "KRICN, 126.45, 37.47"    // Incheon, on Yeongjong Island; UNECE placed it 24 km east.
    })
    void locatePlacesCorrectedAirportCodesAtTheirAirports(String code, double lon, double lat) {
        ResolvedLocation resolved = TradeRoutes.locate(code);

        assertThat(resolved.source()).isEqualTo("unlocode");
        UnLocode entry = DefaultTradeRouterEngine.getDefault().unLocodes().getByCode(code);
        assertThat(entry).as("%s must be a UN/LOCODE", code).isNotNull();
        assertThat(entry.coordinateSource()).startsWith(MARKER);
        assertThat(Haversine.distanceKm(resolved.coordinate(), new Coordinate(lon, lat))).isLessThan(2.0);
    }

    @Test
    void movementRoutesAnAirLegToBoaVistaCapeVerdeNotBrazil() {
        MovementPlan plan = MovementPlan
                .from(Waypoint.airport("PTLIS"))
                .thenTo(Waypoint.airport("CVBVC"), TransportMode.AIR);

        MovementResult movement = TradeRoutes.calculateMovement(plan);

        // Lisbon to Boa Vista, Cape Verde is about 2,850 km; the old position in Brazil gave about 6,550 km.
        assertThat(movement.totalLength()).isBetween(2_500.0, 3_000.0);
    }
}
