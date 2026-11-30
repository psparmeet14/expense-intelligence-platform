package com.xpsb.eip.advisor;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Advisor thresholds (prefix {@code eip.advisor}, mirroring {@code eip.query.*}). All have
 * sensible code defaults so the advisor boots with no config. Tunable without a rebuild.
 */
@Component
@ConfigurationProperties(prefix = "eip.advisor")
public class AdvisorProps {

    /** A purchase eating more than this fraction of remaining room is a STRETCH, not COMFORTABLE. */
    private double stretchShare = 0.5;

    /** A category running this fraction above its typical monthly average raises a drift insight. */
    private double driftThreshold = 0.25;

    /** Trailing complete months averaged for the essential-spend baseline (locked: 6). */
    private int essentialWindowMonths = 6;

    /** Trailing complete months averaged for the savings-rate expense figure. */
    private int savingsWindowMonths = 6;

    public double getStretchShare() { return stretchShare; }
    public void setStretchShare(double stretchShare) { this.stretchShare = stretchShare; }

    public double getDriftThreshold() { return driftThreshold; }
    public void setDriftThreshold(double driftThreshold) { this.driftThreshold = driftThreshold; }

    public int getEssentialWindowMonths() { return essentialWindowMonths; }
    public void setEssentialWindowMonths(int essentialWindowMonths) { this.essentialWindowMonths = essentialWindowMonths; }

    public int getSavingsWindowMonths() { return savingsWindowMonths; }
    public void setSavingsWindowMonths(int savingsWindowMonths) { this.savingsWindowMonths = savingsWindowMonths; }
}
