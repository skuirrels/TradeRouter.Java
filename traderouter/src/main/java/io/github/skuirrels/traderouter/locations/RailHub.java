package io.github.skuirrels.traderouter.locations;

import io.github.skuirrels.traderouter.common.Coordinate;

import java.util.Objects;

/**
 * A freight rail hub: an intermodal terminal where trailers and containers move between rail and road or ship, never
 * a passenger station.
 *
 * @param id         the source's own identifier, stable across rebuilds of the data: "ntad-17" for NTAD's OBJECTID 17
 * @param name       the terminal's name as the source gives it, such as "Chicago, IL - Corwith" or "Seaport"
 * @param country    two-letter ISO country code
 * @param code       the UN/LOCODE of the city the hub serves (USCHI for each Chicago terminal), or null when none was found
 * @param city       the city of the terminal's address, or null
 * @param state      the state or province of the terminal's address, or null
 * @param railroads  the railroads serving the hub as the source writes them, such as "BNSF, UP via OYLO", or null
 * @param coordinate the terminal's position
 */
public record RailHub(String id, String name, String country, String code, String city, String state, String railroads,
                      Coordinate coordinate) {

    /** Creates a hub, requiring its identifier, name, country and position. */
    public RailHub {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(country, "country");
        Objects.requireNonNull(coordinate, "coordinate");
    }
}
