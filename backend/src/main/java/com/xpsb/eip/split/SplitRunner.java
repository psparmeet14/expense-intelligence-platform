package com.xpsb.eip.split;

import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.SplitRowProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * One-shot split batch — only under the {@code split} profile (no web server). Spec order:
 * <b>report the candidate counts first</b>, then process. The deterministic pre-filter runs
 * here in Java ({@link SplitCandidateFilter}); non-candidates are bulk-marked
 * NOT_SPLITTABLE without an LLM call. {@code --dry-run} stops after the report.
 *
 * <p>Usage: {@code -Dspring-boot.run.profiles=split
 * [-Dspring-boot.run.arguments="--dry-run | --limit=N | --refresh"]} with
 * {@code OPENAI_API_KEY} set. Idempotent: default touches only {@code split_status IS NULL}
 * rows; {@code --refresh} re-proposes machine verdicts, never human ones.
 */
@Component
@Profile("split")
public class SplitRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SplitRunner.class);
    private static final int PROGRESS_EVERY = 25;

    private final TransactionRepository repository;
    private final SplitService splitService;
    private final TransactionTemplate tx;

    public SplitRunner(TransactionRepository repository, SplitService splitService, TransactionTemplate tx) {
        this.repository = repository;
        this.splitService = splitService;
        this.tx = tx;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean refresh = args.containsOption("refresh");
        boolean dryRun = args.containsOption("dry-run");
        Integer limit = parseLimit(args);

        List<SplitRowProjection> rows = repository.findRowsToSplit(refresh);
        List<SplitRowProjection> candidates = rows.stream()
                .filter(r -> SplitCandidateFilter.isCandidate(r.getDescription())).toList();
        List<String> nonCandidateIds = rows.stream()
                .filter(r -> !SplitCandidateFilter.isCandidate(r.getDescription()))
                .map(SplitRowProjection::getTxnId).toList();

        // Spec acceptance: the count report comes FIRST, before any processing.
        log.info("split: {} row(s) in scope (refresh={}) — {} multi-item candidates, {} single-item (free NOT_SPLITTABLE)",
                rows.size(), refresh, candidates.size(), nonCandidateIds.size());
        if (dryRun) {
            log.info("split: --dry-run — no writes, no LLM calls");
            return;
        }

        if (!nonCandidateIds.isEmpty()) {
            Integer marked = tx.execute(s -> repository.markNotSplittable(nonCandidateIds));
            log.info("split: {} row(s) marked NOT_SPLITTABLE by the pre-filter", marked);
        }

        List<SplitRowProjection> work = (limit == null || limit >= candidates.size())
                ? candidates : candidates.subList(0, limit);
        if (work.isEmpty()) {
            log.warn("split: no candidates to process");
            return;
        }
        log.info("split: processing {} candidate(s){}", work.size(),
                limit == null ? "" : " (--limit " + limit + ")");

        int auto = 0;
        int review = 0;
        int notSplittable = 0;
        int failed = 0;
        int i = 0;
        for (SplitRowProjection row : work) {
            try {
                switch (splitService.process(row.getTxnId(), row.getVersion(), row.getDescription(),
                        row.getAmount(), row.getCategory())) {
                    case VALID -> auto++;
                    case NEEDS_REVIEW -> review++;
                    case NOT_SPLITTABLE -> notSplittable++;
                }
            } catch (RuntimeException e) {
                // Leave the row as it is, so a re-run retries it (or skips it, if its owner has split
                // it meanwhile); keep the batch going.
                failed++;
                log.warn("split: row {} failed ({}); left as it was", row.getTxnId(), e.getMessage());
            }
            if (++i % PROGRESS_EVERY == 0) {
                log.info("split: {}/{} candidates processed", i, work.size());
            }
        }

        log.info("split complete: {} candidates — {} auto-confirmed (sum gate), {} pending review, "
                        + "{} not splittable, {} failed",
                work.size(), auto, review, notSplittable, failed);
    }

    /** {@code --limit=N} (last one wins); absent → all candidates. Must be positive. */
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
