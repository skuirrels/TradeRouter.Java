package io.github.skuirrels.traderouter.movements;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses leg lines in the form
 * {@code [Pickup|Delivery][[run]] [from] [port|place|airport|station|terminal|depot] CODE to [...] CODE MODE [N kg] [N TEU]}.
 * Mode and kind words are validated against {@link TransportMode} and {@link LegKind}. A run label in square
 * brackets, such as {@code Pickup[A]}, sets {@link MovementLeg#run()}; a trailing weight or TEU count, in either
 * order, sets {@link MovementLeg#stopKg()} or {@link MovementLeg#stopTeu()}, the cargo collected at the start of a
 * pickup leg or dropped at the end of a delivery leg.
 */
public final class MovementParser {
    // An amount: digits with commas only in groups of three, then an optional decimal part. Digits are any Unicode
    // decimal digit, as .NET's \d matches; only ASCII digits then parse as an amount.
    private static final String AMOUNT = "(?:\\p{Nd}{1,3}(?:,\\p{Nd}{3})+|\\p{Nd}+)(?:\\.\\p{Nd}+)?";

    // Java does not allow a group name twice, so a weight after the TEU count is captured as kgAfter.
    private static final Pattern LEG_LINE = Pattern.compile(
            "^\\s*(?:(?<kind>[a-z]+)(?:\\[(?<run>[^\\[\\]]+)\\])?\\s+)??(?:from\\s+)?"
                    + "(?:(?<fromKind>port|place|airport|station|terminal|depot)\\s+)?"
                    + "(?<from>[A-Z]{2}[A-Z0-9]{3})\\s+to\\s+(?:(?<toKind>port|place|airport|station|terminal|depot)\\s+)?"
                    + "(?<to>[A-Z]{2}[A-Z0-9]{3})\\s+(?<mode>[a-z]+)"
                    + "(?:\\s+(?<kg>" + AMOUNT + ")\\s*kg)?(?:\\s+(?<teu>" + AMOUNT + ")\\s*teu)?"
                    + "(?:\\s+(?<kgAfter>" + AMOUNT + ")\\s*kg)?\\s*\\.?\\s*$",
            Pattern.CASE_INSENSITIVE);

    private static final String EXPECTED_FORM =
            "[Pickup|Delivery][[run]] [port|place|airport|station|terminal|depot] CODE to [port|place|airport|...] CODE Sea|Road|Rail|Air [N kg] [N TEU], weight and TEU in either order";

    private MovementParser() {
    }

    /**
     * Parses one leg per non-blank line. Throws {@link MovementFormatException} naming the first line, by its
     * position in the input text, that does not parse.
     */
    public static List<MovementLeg> parse(String legsText) {
        Objects.requireNonNull(legsText, "legsText");

        List<MovementLeg> legs = new ArrayList<>();
        String[] lines = legsText.split("\n", -1);

        for (int i = 0; i < lines.length; i++) {
            String line = stripCarriageReturn(lines[i]).trim();
            if (line.isEmpty()) {
                continue;
            }

            legs.add(parseLine(line, i + 1));
        }

        if (legs.isEmpty()) {
            throw new MovementFormatException("No legs found.");
        }

        return legs;
    }

    /** Parses a single leg line, returning empty when it is not a recognised leg. */
    public static Optional<MovementLeg> tryParseLine(String line) {
        if (line == null || line.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(parseLine(line.trim(), 1));
        } catch (MovementFormatException e) {
            return Optional.empty();
        }
    }

    private static MovementLeg parseLine(String line, int lineNumber) {
        // Adjacent whitespace patterns backtrack over a long run of spaces, so a padded line that does not parse
        // could take a long time to reject. Every run of whitespace is one separator to the pattern anyway.
        Matcher match = LEG_LINE.matcher(collapseWhitespace(line));
        if (!match.matches()) {
            throw new MovementFormatException(
                    "Line " + lineNumber + " is not a recognised leg: \"" + line + "\". Expected \"" + EXPECTED_FORM + "\".");
        }

        LegKind kind = LegKind.MAIN;
        String kindText = match.group("kind");
        if (kindText != null) {
            kind = LegKind.tryParse(kindText).orElseThrow(() -> new MovementFormatException(
                    "Line " + lineNumber + ": unknown leg kind \"" + kindText + "\". Expected Pickup, Delivery or Main."));
        }

        if (match.group("kg") != null && match.group("kgAfter") != null) {
            throw new MovementFormatException("Line " + lineNumber + " gives a stop weight twice: \"" + line + "\".");
        }

        String modeText = match.group("mode");
        TransportMode mode = TransportMode.tryParse(modeText).orElseThrow(() -> new MovementFormatException(
                "Line " + lineNumber + ": unknown transport mode \"" + modeText + "\". Expected Sea, Road, Rail or Air."));

        String run = match.group("run");
        String kg = match.group("kg") != null ? match.group("kg") : match.group("kgAfter");
        return new MovementLeg(
                match.group("from"),
                match.group("to"),
                mode,
                kind,
                parseWaypointKind(match.group("fromKind")),
                parseWaypointKind(match.group("toKind")))
                .withRun(run != null ? trimSpaces(run) : null)
                .withStopKg(parseAmount(kg, lineNumber, "kg"))
                .withStopTeu(parseAmount(match.group("teu"), lineNumber, "TEU"));
    }

    // Each run of whitespace, as .NET's char.IsWhiteSpace defines it, becomes one space.
    private static String collapseWhitespace(String line) {
        StringBuilder collapsed = new StringBuilder(line.length());
        boolean inWhitespace = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (isNetWhiteSpace(c)) {
                if (!inWhitespace) {
                    collapsed.append(' ');
                }
                inWhitespace = true;
            } else {
                collapsed.append(c);
                inWhitespace = false;
            }
        }
        return collapsed.toString();
    }

    // After collapseWhitespace every whitespace character is a space, so .NET's Trim removes only spaces here.
    private static String trimSpaces(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == ' ') {
            start++;
        }
        while (end > start && text.charAt(end - 1) == ' ') {
            end--;
        }
        return text.substring(start, end);
    }

    // .NET's char.IsWhiteSpace: space, line and paragraph separators, U+0009 to U+000D and U+0085.
    private static boolean isNetWhiteSpace(char c) {
        return Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == '\u0085';
    }

    private static Double parseAmount(String value, int lineNumber, String unit) {
        if (value == null) {
            return null;
        }
        // The pattern only admits commas in groups of three, so a typo such as "12,00" fails to match. Like .NET's
        // invariant number parsing, only ASCII digits are read.
        String digits = value.replace(",", "");
        double amount = Double.NaN;
        if (digits.chars().allMatch(c -> (c >= '0' && c <= '9') || c == '.')) {
            amount = Double.parseDouble(digits);
        }
        if (!(amount > 0)) {
            throw new MovementFormatException("Line " + lineNumber + ": \"" + value + " " + unit + "\" is not a positive amount.");
        }
        return amount;
    }

    private static WaypointKind parseWaypointKind(String value) {
        if (value == null) {
            return WaypointKind.UNSPECIFIED;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "" -> WaypointKind.UNSPECIFIED;
            case "place" -> WaypointKind.PLACE;
            case "port" -> WaypointKind.PORT;
            case "airport" -> WaypointKind.AIRPORT;
            case "station" -> WaypointKind.STATION;
            case "terminal" -> WaypointKind.TERMINAL;
            case "depot" -> WaypointKind.DEPOT;
            default -> throw new IllegalStateException("Unreachable waypoint kind '" + value + "'.");
        };
    }

    private static String stripCarriageReturn(String line) {
        int end = line.length();
        while (end > 0 && line.charAt(end - 1) == '\r') {
            end--;
        }
        return line.substring(0, end);
    }
}
