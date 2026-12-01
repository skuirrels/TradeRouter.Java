package io.github.skuirrels.traderouter;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

// Expected strings are what .NET 10 and 11 write for N0 with CultureInfo.InvariantCulture.
class NetN0FormatTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0.5|0", "1.5|2", "2.5|2", "4.5|4", "2480.5|'2,480'", "-0.5|-0", "-0.4|-0", "-0.0|-0", "2.675|3",
            "1234567.25|'1,234,567'", "NaN|NaN", "Infinity|Infinity"})
    void n0RoundsAnExactHalfToEven(double value, String expected) {
        assertThat(DefaultTradeRouterEngine.n0(value)).isEqualTo(expected);
    }
}
