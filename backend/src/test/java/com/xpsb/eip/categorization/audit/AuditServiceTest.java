package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.categorization.CategorizationResult;
import com.xpsb.eip.categorization.Categorizer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuditServiceTest {

    @Test
    void scoresBlind_pairsHumanLabelWithPrediction() {
        // stub port: right on groceries, wrong on the bill — and asserts the call is BLIND
        Categorizer stub = input -> {
            assertThat(input.knownCategory())
                    .as("audit must never leak the human label to the model")
                    .isNull();
            if (input.description().startsWith("grocery")) {
                return new CategorizationResult("Groceries", new BigDecimal("0.90"), "food");
            }
            return new CategorizationResult("Utilities", new BigDecimal("0.40"), "guess");
        };
        AuditService service = new AuditService(stub);

        AuditRun run = service.audit(List.of(
                new AuditRow("t1", "grocery store milk", "Groceries"),
                new AuditRow("t2", "electricity", "Bills")));

        assertThat(run.items()).hasSize(2);
        assertThat(run.report().total()).isEqualTo(2);
        assertThat(run.report().correct()).isEqualTo(1);
        assertThat(run.report().accuracy()).isEqualTo(0.5);

        AuditItem first = run.items().get(0);
        assertThat(first.actual()).isEqualTo("Groceries");
        assertThat(first.predicted()).isEqualTo("Groceries");
        assertThat(first.confidence()).isEqualByComparingTo("0.90");
        assertThat(first.correct()).isTrue();

        AuditItem second = run.items().get(1);
        assertThat(second.actual()).isEqualTo("Bills");
        assertThat(second.predicted()).isEqualTo("Utilities");
        assertThat(second.correct()).isFalse();
    }

    @Test
    void emptyRows_produceEmptyRun_portNotCalled() {
        Categorizer failIfCalled = input -> {
            throw new AssertionError("categorizer must not be called for empty input");
        };

        AuditRun run = new AuditService(failIfCalled).audit(List.of());

        assertThat(run.items()).isEmpty();
        assertThat(run.report().total()).isZero();
        assertThat(run.report().accuracy()).isZero();
    }
}
