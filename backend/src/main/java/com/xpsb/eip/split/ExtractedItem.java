package com.xpsb.eip.split;

import java.math.BigDecimal;

/** One line item as extracted/proposed: "lunch" 30.00, optionally with a subcategory. */
public record ExtractedItem(String label, BigDecimal amount, String subcategory) {
}
