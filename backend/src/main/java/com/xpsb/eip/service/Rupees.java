package com.xpsb.eip.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Rupees in a sentence, grouped the Indian way (₹2,35,000), with paise only when there are any. */
public final class Rupees {

    private Rupees() {
    }

    public static String of(BigDecimal amount) {
        String digits = amount.abs().setScale(2, RoundingMode.HALF_UP).toPlainString();
        int point = digits.length() - 3;
        // The last three digits, then groups of two.
        String whole = digits.substring(0, point).replaceAll("(?<=\\d)(?=(\\d\\d)*\\d{3}$)", ",");
        String paise = digits.substring(point);
        return (amount.signum() < 0 ? "-₹" : "₹") + whole + (paise.equals(".00") ? "" : paise);
    }
}
