package io.github.skuirrels.traderouter.movements;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

// Expected strings are what .NET 10 and 11 write with CultureInfo.InvariantCulture.
class NetNumberFormatTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0.5|0", "1.5|2", "2.5|2", "4.5|4", "2480.5|'2,480'", "-0.5|-0", "-2.5|-2", "-0.4|-0", "-0.0|-0",
            "2.675|3", "1234567.25|'1,234,567'", "1e16|'10,000,000,000,000,000'", "NaN|NaN", "Infinity|Infinity",
            "-Infinity|-Infinity"})
    void n0RoundsAnExactHalfToEven(double value, String expected) {
        assertThat(NetNumberFormat.n0(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2.25|2.2", "0.25|0.2", "0.125|0.1", "0.35|0.3", "0.45|0.5", "0.15|0.1", "0.05|0.1", "2.35|2.4",
            "1234567.25|'1,234,567.2'", "-0.0|-0.0", "1e-320|0.0", "2480.5|'2,480.5'"})
    void n1RoundsAnExactHalfToEvenOnTheBinaryValue(double value, String expected) {
        assertThat(NetNumberFormat.n1(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"0.5|0", "2.5|2", "4.5|4", "2480.5|2480", "-0.5|-0", "1500.4|1500"})
    void f0RoundsAnExactHalfToEvenWithoutSeparators(double value, String expected) {
        assertThat(NetNumberFormat.f0(value)).isEqualTo(expected);
    }

    // The custom format rounds to 15 significant digits, then breaks a half away from zero.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2.25|2.3", "0.25|0.3", "0.15|0.2", "0.05|0.1", "73.4|73.4", "10|10", "2480.5|'2,480.5'",
            "1234567.25|'1,234,567.3'", "-999.7499999999999|-999.8", "-99.94999999999999|-100", "-0.0|-0",
            "-0.04|-0", "5e-6|0", "1e16|'10,000,000,000,000,000'"})
    void groupedUpToOneDecimalMatchesTheCustomFormat(double value, String expected) {
        assertThat(NetNumberFormat.groupedUpToOneDecimal(value)).isEqualTo(expected);
    }
}
