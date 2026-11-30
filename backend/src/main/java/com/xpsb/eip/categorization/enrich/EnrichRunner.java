package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.AuditRowProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * One-shot enrich backfill — only active under the {@code enrich} profile (no web
 * server). Runs each row through {@link CategorizationService} and writes back the
 * merchant/subcategory + categorization provenance. Idempotent (spec §9): the default
 * run touches only rows lacking a merchant or flagged {@code PENDING_REVIEW};
 * {@code --refresh} re-runs everything; {@code --limit=N} samples.
 *
 * <p>Usage: {@code --spring.profiles.active=enrich [--refresh] [--limit=N]}, with
 * {@code OPENAI_API_KEY} in the environment. Run after load + reclassify/recategorize so
 * it sees the final corrected categories.
 */
@Component
@Profile("enrich")
public class EnrichRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EnrichRunner.class);
    private static final int PROGRESS_EVERY = 50;

    private final TransactionRepository repository;
    private final CategorizationService categorizationService;

    public EnrichRunner(TransactionRepository repository, CategorizationService categorizationService) {
        this.repository = repository;
        this.categorizationService = categorizationService;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean refresh = args.containsOption("refresh");
        Integer limit = parseLimit(args);

        List<AuditRowProjection> rows = (limit == null)
                ? repository.findRowsToEnrich(refresh)
                : repository.findRowsToEnrich(refresh, limit);
        log.info("enrich: {} row(s) to process (refresh={}{}) — rule → LLM pipeline",
                rows.size(), refresh, limit == null ? "" : ", --limit " + limit);
        if (rows.isEmpty()) {
            log.warn("enrich: nothing to do (no rows match the filter)");
            return;
        }

        int ruleHits = 0;
        int autoConfirmed = 0;
        int pendingReview = 0;
        int i = 0;
        for (AuditRowProjection row : rows) {
            EnrichmentResult result = categorizationService.enrich(row.getDescription(), row.getCategory());
            repository.updateEnrichment(row.getTxnId(), result.merchant(), result.subcategory(),
                    result.source().name(), result.confidence(), result.status().name());

            if (result.source() == Source.RULE) {
                ruleHits++;
            }
            if (result.status() == Status.AUTO_CONFIRMED) {
                autoConfirmed++;
            } else {
                pendingReview++;
            }
            if (++i % PROGRESS_EVERY == 0) {
                log.info("enrich: {}/{} rows written", i, rows.size());
            }
        }

        log.info("enrich complete: {} rows — {} rule / {} LLM; {} auto-confirmed, {} pending review",
                rows.size(), ruleHits, rows.size() - ruleHits, autoConfirmed, pendingReview);
    }

    /** {@code --limit=N} (last one wins); absent → all matching rows. Must be positive. */
    private static Integer parseLimit(ApplicationArguments args) {
        List<String> values = args.getOptionValues("limit");
        if (values == null || values.isEmpty()) {
            return null;
        }
        int limit = Integer.parseInt(values.get(values.size() - 1).trim());
        if (limit <= 0) {
            throw new IllegalArgumentException("--limit must be a positive integer, got " + limit);
        }
        return limit;
    }
}
