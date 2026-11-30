package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.categorization.Categories;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AuditMetricsTest {

    private static AuditItem item(String actual, String predicted, String confidence) {
        return new AuditItem("t-" + actual + "-" + predicted, actual + " desc",
                actual, predicted, confidence == null ? null : new BigDecimal(confidence));
    }

    private static CategoryStat statFor(AuditReport report, String category) {
        return report.perCategory().stream()
                .filter(s -> s.category().equals(category))
                .findFirst().orElseThrow();
    }

    @Test
    void emptyInput_isAllZeros_noDivideByZero() {
        AuditReport report = AuditMetrics.compute(List.of());

        assertThat(report.total()).isZero();
        assertThat(report.correct()).isZero();
        assertThat(report.accuracy()).isZero();
        assertThat(report.invalidCount()).isZero();
        assertThat(report.misclassified()).isEmpty();
        // all 11 categories present, every rate 0 (not NaN)
        assertThat(report.perCategory()).hasSize(Categories.ALL.size());
        assertThat(report.perCategory()).allSatisfy(s -> {
            assertThat(s.precision()).isZero();
            assertThat(s.recall()).isZero();
            assertThat(s.f1()).isZero();
        });
        // 5 standard bands, all empty with 0 accuracy, no n/a band
        assertThat(report.confidenceBuckets()).hasSize(5);
        assertThat(report.confidenceBuckets()).allSatisfy(b -> {
            assertThat(b.count()).isZero();
            assertThat(b.accuracy()).isZero();
        });
    }

    @Test
    void singleCorrectRow() {
        AuditReport report = AuditMetrics.compute(List.of(item("Groceries", "Groceries", "0.9")));

        assertThat(report.total()).isEqualTo(1);
        assertThat(report.correct()).isEqualTo(1);
        assertThat(report.accuracy()).isEqualTo(1.0);
        assertThat(report.misclassified()).isEmpty();

        CategoryStat groceries = statFor(report, "Groceries");
        assertThat(groceries.support()).isEqualTo(1);
        assertThat(groceries.predicted()).isEqualTo(1);
        assertThat(groceries.truePositives()).isEqualTo(1);
        assertThat(groceries.precision()).isEqualTo(1.0);
        assertThat(groceries.recall()).isEqualTo(1.0);
        assertThat(groceries.f1()).isEqualTo(1.0);
    }

    @Test
    void singleWrongRow_landsInMisclassifiedAndConfusion() {
        AuditReport report = AuditMetrics.compute(List.of(item("Bills", "Utilities", "0.7")));

        assertThat(report.accuracy()).isZero();
        assertThat(report.misclassified()).hasSize(1);
        assertThat(report.misclassified().get(0).actual()).isEqualTo("Bills");
        assertThat(report.misclassified().get(0).predicted()).isEqualTo("Utilities");
        assertThat(report.confusionCount("Bills", "Utilities")).isEqualTo(1);
        assertThat(report.confusionCount("Bills", "Bills")).isZero();

        // Bills: predicted 0 → precision 0; support 1, tp 0 → recall 0
        CategoryStat bills = statFor(report, "Bills");
        assertThat(bills.support()).isEqualTo(1);
        assertThat(bills.predicted()).isZero();
        assertThat(bills.precision()).isZero();
        assertThat(bills.recall()).isZero();

        // Utilities: predicted 1 but 0 true positives → precision 0; support 0 → recall 0
        CategoryStat utilities = statFor(report, "Utilities");
        assertThat(utilities.support()).isZero();
        assertThat(utilities.predicted()).isEqualTo(1);
        assertThat(utilities.truePositives()).isZero();
        assertThat(utilities.precision()).isZero();
        assertThat(utilities.recall()).isZero();
    }

    @Test
    void overallAccuracyAndPerCategoryPrecisionRecall() {
        // Groceries: 2 correct, 1 predicted-as-Transport (missed) → support 3, tp 2
        // Transport: 1 correct + 1 false-positive from Groceries → predicted 2, tp 1
        List<AuditItem> items = List.of(
                item("Groceries", "Groceries", "0.9"),
                item("Groceries", "Groceries", "0.9"),
                item("Groceries", "Transport", "0.5"),
                item("Transport", "Transport", "0.8"));

        AuditReport report = AuditMetrics.compute(items);

        assertThat(report.total()).isEqualTo(4);
        assertThat(report.correct()).isEqualTo(3);
        assertThat(report.accuracy()).isEqualTo(0.75);

        CategoryStat groceries = statFor(report, "Groceries");
        assertThat(groceries.support()).isEqualTo(3);
        assertThat(groceries.predicted()).isEqualTo(2);
        assertThat(groceries.truePositives()).isEqualTo(2);
        assertThat(groceries.precision()).isEqualTo(1.0);              // 2/2
        assertThat(groceries.recall()).isCloseTo(2.0 / 3.0, within(1e-9));

        CategoryStat transport = statFor(report, "Transport");
        assertThat(transport.support()).isEqualTo(1);
        assertThat(transport.predicted()).isEqualTo(2);
        assertThat(transport.truePositives()).isEqualTo(1);
        assertThat(transport.precision()).isEqualTo(0.5);             // 1/2
        assertThat(transport.recall()).isEqualTo(1.0);                // 1/1
        // f1 = 2*0.5*1/(1.5)
        assertThat(transport.f1()).isCloseTo(2 * 0.5 * 1.0 / 1.5, within(1e-9));
    }

    @Test
    void invalidPredictionCounted_andNeverMatchesActual() {
        List<AuditItem> items = List.of(
                item("Home", Categories.INVALID, "0.3"),
                item("Home", "Home", "0.9"));

        AuditReport report = AuditMetrics.compute(items);

        assertThat(report.invalidCount()).isEqualTo(1);
        assertThat(report.correct()).isEqualTo(1);
        assertThat(report.accuracy()).isEqualTo(0.5);
        assertThat(report.confusionCount("Home", Categories.INVALID)).isEqualTo(1);
        // INVALID is not one of the 11 → no CategoryStat row for it
        assertThat(report.perCategory()).noneMatch(s -> s.category().equals(Categories.INVALID));
    }

    @Test
    void confidenceBuckets_partitionByBandWithInclusiveTop() {
        List<AuditItem> items = List.of(
                item("Groceries", "Transport", "0.10"),   // [0.0,0.2) wrong
                item("Groceries", "Groceries", "0.20"),   // [0.2,0.4) correct — lower edge inclusive
                item("Bills", "Bills", "0.80"),           // [0.8,1.0] correct — lower edge inclusive
                item("Rent", "Rent", "1.00"));            // [0.8,1.0] correct — 1.0 in last band

        AuditReport report = AuditMetrics.compute(items);
        List<ConfidenceBucket> b = report.confidenceBuckets();

        assertThat(b).hasSize(5);
        assertThat(b.get(0).label()).isEqualTo("[0.0, 0.2)");
        assertThat(b.get(0).count()).isEqualTo(1);
        assertThat(b.get(0).correct()).isZero();
        assertThat(b.get(0).accuracy()).isZero();

        assertThat(b.get(1).label()).isEqualTo("[0.2, 0.4)");
        assertThat(b.get(1).count()).isEqualTo(1);
        assertThat(b.get(1).accuracy()).isEqualTo(1.0);

        assertThat(b.get(2).count()).isZero();   // [0.4,0.6)
        assertThat(b.get(3).count()).isZero();   // [0.6,0.8)

        assertThat(b.get(4).label()).isEqualTo("[0.8, 1.0]");
        assertThat(b.get(4).count()).isEqualTo(2);        // 0.80 and 1.00
        assertThat(b.get(4).accuracy()).isEqualTo(1.0);
    }

    @Test
    void nullConfidence_goesToSeparateNaBand() {
        List<AuditItem> items = List.of(
                item("Groceries", "Groceries", "0.9"),
                item("Bills", "Utilities", null));

        AuditReport report = AuditMetrics.compute(items);
        List<ConfidenceBucket> b = report.confidenceBuckets();

        assertThat(b).hasSize(6);   // 5 standard + n/a
        ConfidenceBucket na = b.get(5);
        assertThat(na.label()).isEqualTo("n/a (no confidence)");
        assertThat(na.count()).isEqualTo(1);
        assertThat(na.correct()).isZero();
        assertThat(na.accuracy()).isZero();
    }
}
