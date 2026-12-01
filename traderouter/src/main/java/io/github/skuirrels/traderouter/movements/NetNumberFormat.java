package io.github.skuirrels.traderouter.movements;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Formats numbers as .NET does in the invariant culture. The standard formats {@code N0}, {@code N1} and {@code F0}
 * round the exact binary value and break an exact half to even, so 2.5 is "2" and 2.25 is "2.2". The custom format
 * {@code #,0.#} first rounds to 15 significant digits and then breaks a half away from zero, so 2.25 is "2.3".
 * Negative values that round to zero keep their sign, as in "-0".
 */
final class NetNumberFormat {
    private static final MathContext CUSTOM_FORMAT_PRECISION = new MathContext(15, RoundingMode.HALF_EVEN);

    private NetNumberFormat() {
    }

    /** Formats as .NET's {@code N0}: no decimals, comma thousands separators, an exact half to even. */
    static String n0(double value) {
        return halfEven("#,##0", value);
    }

    /** Formats as .NET's {@code N1}: one decimal, comma thousands separators, an exact half to even. */
    static String n1(double value) {
        return halfEven("#,##0.0", value);
    }

    /** Formats as .NET's {@code F0}: no decimals, no separators, an exact half to even. */
    static String f0(double value) {
        return halfEven("0", value);
    }

    /** Formats as .NET's custom {@code #,0.#}: comma thousands separators and at most one decimal. */
    static String groupedUpToOneDecimal(double value) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        BigDecimal rounded = new BigDecimal(value).round(CUSTOM_FORMAT_PRECISION).setScale(1, RoundingMode.HALF_UP);
        String text = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(rounded);
        // BigDecimal has no negative zero, but .NET writes "-0" for -0.0 and for negatives that round to zero.
        return Math.copySign(1.0, value) < 0 && !text.startsWith("-") ? "-" + text : text;
    }

    // DecimalFormat rounds the exact binary value. It is not thread-safe, so each call makes its own.
    private static String halfEven(String pattern, double value) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        return format.format(value);
    }
}
