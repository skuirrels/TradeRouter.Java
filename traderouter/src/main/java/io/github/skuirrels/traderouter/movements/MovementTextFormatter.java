package io.github.skuirrels.traderouter.movements;

import io.github.skuirrels.traderouter.geojson.TradeRouterProperties;
import io.github.skuirrels.traderouter.passages.Passage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Renders a {@link MovementResult} as the fixed-width text report returned by {@link MovementResult#toText()}.
 */
final class MovementTextFormatter {
    // The line breaks .NET's ReplaceLineEndings recognises: CRLF first, then CR, LF, NEL, LS, PS and FF.
    private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n|[\\r\\n\\u0085\\u2028\\u2029\\f]");

    private MovementTextFormatter() {
    }

    // The Basis column fits the longest basis, "teu_average_weight", with a space before it.
    static String format(MovementResult movement, boolean includeExplanations) {
        StringBuilder output = new StringBuilder();
        // The Kind column is 10 wide, as it always was, and widens only when a run label such as "Delivery[12]" needs it.
        int kindWidth = 10;
        for (LegResult leg : movement.legs()) {
            kindWidth = Math.max(kindWidth, formatKind(leg).length() + 1);
        }
        appendLine(output, String.format(Locale.ROOT,
                "%-4s%s%-6s%-7s%-7s%9s %20s%24s%16s%16s%12s%20s  Choke points",
                "Leg", padRight("Kind", kindWidth), "Mode", "From", "To", "Distance", "Distance basis", "Modelled transit time", "CO2e rate",
                "CO2e per tonne", "CO2e total", "Basis"));
        appendLine(output, String.format(Locale.ROOT,
                "%s%9s %20s%24s%16s%16s%12s",
                padRight("", 24 + kindWidth), "", "", "hours", "g per t-km", "kg per t cargo", "kg"));

        for (LegResult leg : movement.legs()) {
            appendLine(output, String.format(Locale.ROOT,
                    "%-4d%s%-6s%-7s%-7s%9s %s%20s%24s%16s%16s%12s%20s  %s",
                    leg.sequence(),
                    padRight(formatKind(leg), kindWidth),
                    leg.leg().mode().displayName(),
                    leg.from().label(),
                    leg.to().label(),
                    n0(leg.length()),
                    movement.units(),
                    orEmpty(leg.feature().properties().getDistanceBasis()),
                    n1(leg.transitHours()),
                    n1(leg.co2eGramsPerTonneKm()),
                    n1(leg.co2eKgPerTonne()),
                    formatNullable(leg.co2eKg()),
                    orEmpty(leg.co2eBasis()),
                    formatPassages(leg.feature().properties().getTraversedPassages())));
        }

        appendLine(output, String.format(Locale.ROOT,
                "%s%9s %s%20s%24s%16s%16s%12s%20s  %s",
                padRight("Total", 24 + kindWidth),
                n0(movement.totalLength()),
                movement.units(),
                "",
                n1(movement.totalTransitHours()),
                "",
                n1(movement.totalCo2eKgPerTonne()),
                formatNullable(movement.totalCo2eKg()),
                "",
                formatCargo(movement)));
        appendLine(output, String.format(Locale.ROOT,
                "Modelled minimum = %s h travel + %s h sea operations + %s h port handling + %s h connections%s = %s h (%s days)",
                n1(movement.totalDurationHours()),
                n1(movement.totalOperationalAllowanceHours()),
                n0(movement.totalPortHours()),
                n0(movement.totalConnectionHours()),
                formatRailAllowances(movement),
                n1(movement.totalTransitHours()),
                n1(movement.totalTransitHours() / 24.0)));
        if (movement.criticalPath().size() != movement.legs().size()) {
            List<String> sequences = new ArrayList<>(movement.criticalPath().size());
            for (int sequence : movement.criticalPath()) {
                sequences.add(Integer.toString(sequence));
            }
            appendLine(output, String.format(Locale.ROOT,
                    "%-14s = legs %s: the slowest pickup run, main carriage and the slowest delivery run",
                    "Critical path", String.join(", ", sequences)));
        }
        appendFallbackWarnings(output, movement);

        if (includeExplanations) {
            appendLine(output, formatDistanceBasisExplanation(movement));
            appendLine(output, "Timing         = planning lower bound from configured assumptions; excludes carrier schedules, customs and disruption");
            appendLine(output, "CO2e rate      = grams of CO2e emitted moving 1 tonne 1 km (configured factor for the mode)");
            appendLine(output, "CO2e per tonne = rate × leg distance: kg of CO2e for each tonne of cargo carried over the leg");
            appendLine(output, formatTotalExplanation(movement));
        }

        return output.toString().stripTrailing();
    }

    // One line per leg whose distance fell back: a road-route provider was unavailable or out of coverage, or the
    // rail network could not route the leg. A leg with a location_warning, which usually means a wrong code or
    // coordinate, gets a "location" line too. Printed with or without explanations; nothing when no leg warns.
    // The label is padded to the 14 characters of "Distance basis", like the footnotes below it.
    private static void appendFallbackWarnings(StringBuilder output, MovementResult movement) {
        for (LegResult leg : movement.legs()) {
            TradeRouterProperties properties = leg.feature().properties();
            if (properties.isDistanceFallback()) {
                appendWarning(output, "Leg " + leg.sequence() + " warning", properties.getDistanceWarning());
            }
            appendWarning(output, "Leg " + leg.sequence() + " location", properties.getLocationWarning());
        }
    }

    private static void appendWarning(StringBuilder output, String label, String text) {
        if (text == null) {
            return;
        }
        String warning = toSingleLine(text);
        if (!warning.isEmpty()) {
            appendLine(output, String.format(Locale.ROOT, "%-14s = %s", label, warning));
        }
    }

    // A provider message can contain line breaks; each warning stays on one line of the report. Every line break
    // that .NET's ReplaceLineEndings recognises (CR, LF, CRLF, NEL, LS, PS and FF) becomes one space, and trailing
    // whitespace, as .NET's char.IsWhiteSpace defines it, is removed so a warning prints the same wherever it falls
    // in the report. A warning that is only whitespace comes back empty and is not printed.
    static String toSingleLine(String text) {
        String singleLine = LINE_BREAK.matcher(text).replaceAll(" ");
        int end = singleLine.length();
        while (end > 0 && isNetWhiteSpace(singleLine.charAt(end - 1))) {
            end--;
        }
        return singleLine.substring(0, end);
    }

    // .NET's char.IsWhiteSpace: space, line and paragraph separators, U+0009 to U+000D and U+0085.
    private static boolean isNetWhiteSpace(char c) {
        return Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == '\u0085';
    }

    // Rail allowances default to zero; the summary names them only when a request sets them.
    private static String formatRailAllowances(MovementResult movement) {
        if (movement.totalRailTerminalHours() + movement.totalRailInterchangeHours() + movement.totalBorderHours() <= 0.0) {
            return "";
        }
        return String.format(Locale.ROOT, " + %s h rail terminals + %s h rail interchanges + %s h border crossings",
                n0(movement.totalRailTerminalHours()),
                n0(movement.totalRailInterchangeHours()),
                n0(movement.totalBorderHours()));
    }

    /** Formats a number with thousands separators and no decimals, as the .NET "N0" format does. */
    static String n0(double value) {
        return String.format(Locale.ROOT, "%,.0f", value);
    }

    /** Formats a number with thousands separators and one decimal, as the .NET "N1" format does. */
    static String n1(double value) {
        return String.format(Locale.ROOT, "%,.1f", value);
    }

    /** Formats a number with thousands separators and at most one decimal, as the .NET "#,0.#" format does. */
    static String groupedUpToOneDecimal(double value) {
        String text = n1(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    private static String formatPassages(List<String> passages) {
        if (passages == null || passages.isEmpty()) {
            return "";
        }
        List<String> names = new ArrayList<>(passages.size());
        for (String passage : passages) {
            names.add(Passage.getDisplayName(passage));
        }
        return String.join(", ", names);
    }

    private static String formatDistanceBasisExplanation(MovementResult movement) {
        String network = "Distance basis = maritime_network/road_network are network routes";
        String calculated = "; circuity_estimate is a planning estimate; great_circle is straight-line";
        boolean hasExternallyProvidedRoute = false;
        for (LegResult leg : movement.legs()) {
            if ("supplied".equals(leg.feature().properties().getDistanceBasis())) {
                hasExternallyProvidedRoute = true;
                break;
            }
        }

        return hasExternallyProvidedRoute
                ? network + "; supplied is an externally provided route result" + calculated
                : network + calculated;
    }

    private static String formatCargo(MovementResult movement) {
        String tonnes = movement.cargoTonnes() != null
                ? "for " + n0(movement.cargoTonnes()) + " t of cargo"
                : "";
        String teu = movement.cargoTeu() != null
                ? (tonnes.isEmpty() ? "for" : "in") + " " + n0(movement.cargoTeu()) + " TEU"
                : "";
        List<String> parts = new ArrayList<>(2);
        if (!tonnes.isEmpty()) {
            parts.add(tonnes);
        }
        if (!teu.isEmpty()) {
            parts.add(teu);
        }
        return String.join(" ", parts);
    }

    // A leg of a named run shows the run after its kind, such as "Pickup[2]".
    private static String formatKind(LegResult leg) {
        return leg.run() == null
                ? leg.leg().kind().displayName()
                : leg.leg().kind().displayName() + "[" + leg.run() + "]";
    }

    private static String padRight(String text, int width) {
        return text.length() >= width ? text : text + " ".repeat(width - text.length());
    }

    private static String formatNullable(Double value) {
        return value == null ? "" : n0(value);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String formatTotalExplanation(MovementResult movement) {
        if (movement.totalCo2eKg() == null) {
            return "CO2e total     = not calculated because cargo weight or TEU count was not supplied";
        }

        // Legs whose load came from their run's stops are charged on that load, not on the movement's weight.
        boolean runLoads = false;
        for (LegResult leg : movement.legs()) {
            TradeRouterProperties properties = leg.feature().properties();
            if (properties.getCargoKg() != null || properties.getCargoTeu() != null) {
                runLoads = true;
                break;
            }
        }

        if (movement.cargoTeu() == null) {
            return runLoads
                    ? "CO2e total     = kg of CO2e for this shipment: CO2e per tonne × the load each leg carries"
                    : "CO2e total     = kg of CO2e for this shipment: CO2e per tonne × cargo weight";
        }

        Double seaRate = null;
        for (LegResult leg : movement.legs()) {
            if (leg.leg().mode() == TransportMode.SEA) {
                seaRate = leg.feature().properties().getCo2eGramsPerTeuKm();
                break;
            }
        }
        String rate = seaRate != null ? groupedUpToOneDecimal(seaRate) : "the configured";
        return "CO2e total     = kg of CO2e for this shipment: " + rate
                + " g per TEU-km on sea legs, the greater of cargo weight and 10 t per TEU on road and rail legs, cargo weight on air legs"
                + (runLoads ? "; pickup and delivery runs are charged on the load each leg carries" : "");
    }

    private static void appendLine(StringBuilder output, String line) {
        output.append(line).append('\n');
    }
}
