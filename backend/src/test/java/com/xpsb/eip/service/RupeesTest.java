package com.xpsb.eip.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class RupeesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            0         | ₹0
            450       | ₹450
            7000.00   | ₹7,000
            7450.5    | ₹7,450.50
            65000     | ₹65,000
            235000    | ₹2,35,000
            2350000   | ₹23,50,000
            123456789 | ₹12,34,56,789
            0.4       | ₹0.40
            -4200     | -₹4,200
            """)
    void groupsTheIndianWay_withPaiseOnlyWhenThereAreAny(BigDecimal amount, String written) {
        assertThat(Rupees.of(amount)).isEqualTo(written);
    }
}
