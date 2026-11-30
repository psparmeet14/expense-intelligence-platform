package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.AuditRowProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/**
 * One-shot CLI job for the blind categorization audit — only active under the
 * {@code audit} profile (no web server, see {@code application-audit.yml}). Reads the
 * labelled expense rows, runs them blind through {@link AuditService}, and writes the
 * markdown + CSV report under a gitignored {@code reports/} directory. It never writes
 * to the database.
 *
 * <p>Usage: {@code --spring.profiles.active=audit [--limit=N]}, with {@code OPENAI_API_KEY}
 * in the environment.
 */
@Component
@Profile("audit")
public class AuditRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuditRunner.class);

    private final TransactionRepository repository;
    private final AuditService auditService;
    private final AuditReportWriter reportWriter = new AuditReportWriter();
    private final String model;
    private final String reportsDir;

    public AuditRunner(TransactionRepository repository,
                       AuditService auditService,
                       @Value("${spring.ai.openai.chat.options.model:unknown}") String model,
                       @Value("${eip.audit.reports-dir:reports}") String reportsDir) {
        this.repository = repository;
        this.auditService = auditService;
        this.model = model;
        this.reportsDir = reportsDir;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Integer limit = parseLimit(args);

        List<AuditRowProjection> rows = (limit == null)
                ? repository.findExpenseRowsForAudit()
                : repository.findExpenseRowsForAudit(limit);
        log.info("audit: scoring {} expense row(s){} with model {} — read-only, no DB writes",
                rows.size(), limit == null ? "" : " (--limit " + limit + ")", model);

        if (rows.isEmpty()) {
            log.warn("audit: no expense rows found — nothing to score");
            return;
        }

        List<AuditRow> auditRows = rows.stream()
                .map(r -> new AuditRow(r.getTxnId(), r.getDescription(), r.getCategory()))
                .toList();

        AuditRun run = auditService.audit(auditRows);
        AuditRunInfo info = new AuditRunInfo(Instant.now(), model, limit);
        AuditReportWriter.AuditFiles files = reportWriter.write(Path.of(reportsDir), run, info);

        AuditReport report = run.report();
        log.info("audit complete: accuracy {}/{} = {}%, out-of-set predictions {}",
                report.correct(), report.total(),
                String.format("%.2f", report.accuracy() * 100.0), report.invalidCount());
        log.info("audit report: {}", files.markdown().toAbsolutePath());
        log.info("audit csv:    {}", files.csv().toAbsolutePath());
    }

    /** {@code --limit=N} (last one wins); absent → audit all rows. Must be positive. */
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
