package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.categorization.CategorizationInput;
import com.xpsb.eip.categorization.CategorizationResult;
import com.xpsb.eip.categorization.Categorizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the blind audit: for each labelled row, ask the {@link Categorizer} to predict
 * the category from the description alone (the human label is withheld), then score the
 * predictions. Depends only on the port, so it is unit-testable with a stubbed
 * categorizer and never touches the network.
 *
 * <p>Read-only by construction — it produces an {@link AuditRun} and writes nothing to
 * the database.
 */
@Service
@Profile("audit")
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private static final int PROGRESS_EVERY = 50;

    private final Categorizer categorizer;

    public AuditService(Categorizer categorizer) {
        this.categorizer = categorizer;
    }

    public AuditRun audit(List<AuditRow> rows) {
        List<AuditItem> items = new ArrayList<>(rows.size());
        int i = 0;
        for (AuditRow row : rows) {
            // blind: no known category, so the model never sees row.category()
            CategorizationResult result = categorizer.categorize(
                    CategorizationInput.forAudit(row.description()));
            items.add(new AuditItem(row.txnId(), row.description(), row.category(),
                    result.category(), result.confidence()));
            if (++i % PROGRESS_EVERY == 0) {
                log.info("audit: {}/{} rows scored", i, rows.size());
            }
        }
        return new AuditRun(items, AuditMetrics.compute(items));
    }
}
