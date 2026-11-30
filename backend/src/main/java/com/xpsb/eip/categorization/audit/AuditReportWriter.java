package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.categorization.Categories;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Renders an {@link AuditReport} to disk: a human-readable markdown report (the 5
 * required sections plus a run header) and a machine-readable per-row CSV. Rendering is
 * split from IO ({@link #renderMarkdown}/{@link #renderCsv} are pure strings) so the
 * content is unit-testable without a filesystem.
 *
 * <p>The output contains raw transaction descriptions (real financial data) — callers
 * must write under a gitignored {@code reports/} directory.
 */
public class AuditReportWriter {

    private static final DateTimeFormatter FILE_STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    /** Write both files under {@code dir}, returning their paths. */
    public AuditFiles write(Path dir, AuditRun run, AuditRunInfo info) throws IOException {
        Files.createDirectories(dir);
        String stamp = FILE_STAMP.format(info.generatedAt());
        Path markdown = dir.resolve("audit-" + stamp + ".md");
        Path csv = dir.resolve("audit-" + stamp + ".csv");
        Files.writeString(markdown, renderMarkdown(run.report(), info), StandardCharsets.UTF_8);
        Files.writeString(csv, renderCsv(run.items()), StandardCharsets.UTF_8);
        return new AuditFiles(markdown, csv);
    }

    String renderMarkdown(AuditReport report, AuditRunInfo info) {
        StringBuilder sb = new StringBuilder();

        sb.append("# Blind Categorization Audit\n\n");
        sb.append("- Generated: ").append(info.generatedAt()).append('\n');
        sb.append("- Model: ").append(info.model()).append('\n');
        sb.append("- Rows audited: ").append(report.total()).append('\n');
        sb.append("- Limit: ").append(info.limit() == null ? "none" : info.limit()).append('\n');
        sb.append("- Note: read-only audit — no transactions were modified.\n\n");

        // 1. Overall accuracy
        sb.append("## 1. Overall accuracy\n\n");
        sb.append("**Accuracy: ").append(pct(report.accuracy())).append("** (")
                .append(report.correct()).append(" / ").append(report.total()).append(" correct)\n\n");
        sb.append("Invalid (out-of-set) predictions: ").append(report.invalidCount()).append("\n\n");

        // 2. Per-category precision / recall
        sb.append("## 2. Per-category precision / recall\n\n");
        sb.append("| Category | Support | Predicted | TP | Precision | Recall | F1 |\n");
        sb.append("|---|---:|---:|---:|---:|---:|---:|\n");
        for (CategoryStat s : report.perCategory()) {
            sb.append("| ").append(s.category())
                    .append(" | ").append(s.support())
                    .append(" | ").append(s.predicted())
                    .append(" | ").append(s.truePositives())
                    .append(" | ").append(pct(s.precision()))
                    .append(" | ").append(pct(s.recall()))
                    .append(" | ").append(pct(s.f1()))
                    .append(" |\n");
        }
        sb.append('\n');

        // 3. Confusion matrix (rows = actual, columns = predicted)
        sb.append("## 3. Confusion matrix\n\n");
        sb.append("Rows are the human (actual) category; columns are the model's prediction.\n\n");
        List<String> columns = confusionColumns(report);
        sb.append("| actual \\ predicted |");
        for (String c : columns) {
            sb.append(' ').append(c).append(" |");
        }
        sb.append("\n|---|");
        for (int i = 0; i < columns.size(); i++) {
            sb.append("---:|");
        }
        sb.append('\n');
        for (String actual : Categories.ALL) {
            sb.append("| ").append(actual).append(" |");
            for (String predicted : columns) {
                sb.append(' ').append(report.confusionCount(actual, predicted)).append(" |");
            }
            sb.append('\n');
        }
        sb.append('\n');

        // 4. Accuracy by confidence bucket
        sb.append("## 4. Accuracy by confidence bucket\n\n");
        sb.append("| Confidence band | Count | Correct | Accuracy |\n");
        sb.append("|---|---:|---:|---:|\n");
        for (ConfidenceBucket b : report.confidenceBuckets()) {
            sb.append("| ").append(b.label())
                    .append(" | ").append(b.count())
                    .append(" | ").append(b.correct())
                    .append(" | ").append(pct(b.accuracy()))
                    .append(" |\n");
        }
        sb.append('\n');

        // 5. Misclassified
        sb.append("## 5. Misclassified (").append(report.misclassified().size()).append(")\n\n");
        sb.append("| Txn | Description | Actual | Predicted | Confidence |\n");
        sb.append("|---|---|---|---|---:|\n");
        for (AuditItem m : report.misclassified()) {
            sb.append("| ").append(shortId(m.txnId()))
                    .append(" | ").append(mdCell(m.description()))
                    .append(" | ").append(m.actual())
                    .append(" | ").append(m.predicted())
                    .append(" | ").append(m.confidence() == null ? "" : m.confidence().toPlainString())
                    .append(" |\n");
        }
        sb.append('\n');

        return sb.toString();
    }

    String renderCsv(List<AuditItem> items) {
        StringBuilder sb = new StringBuilder();
        sb.append("txn_id,description,actual,predicted,confidence,correct\n");
        for (AuditItem it : items) {
            sb.append(csv(it.txnId())).append(',')
                    .append(csv(it.description())).append(',')
                    .append(csv(it.actual())).append(',')
                    .append(csv(it.predicted())).append(',')
                    .append(it.confidence() == null ? "" : it.confidence().toPlainString()).append(',')
                    .append(it.correct()).append('\n');
        }
        return sb.toString();
    }

    /** Categories.ALL, plus an INVALID column only when the model produced any. */
    private static List<String> confusionColumns(AuditReport report) {
        if (report.invalidCount() == 0) {
            return Categories.ALL;
        }
        List<String> cols = new java.util.ArrayList<>(Categories.ALL);
        cols.add(Categories.INVALID);
        return cols;
    }

    private static String pct(double ratio) {
        return String.format("%.2f%%", ratio * 100.0);
    }

    private static String shortId(String txnId) {
        if (txnId == null) {
            return "";
        }
        return txnId.length() <= 8 ? txnId : txnId.substring(0, 8);
    }

    /** Escape a value for a markdown table cell (pipes and newlines break the table). */
    private static String mdCell(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    /** RFC-4180-ish CSV escaping: quote when the value contains a comma, quote, or newline. */
    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    /** Paths of the two files written by {@link #write}. */
    public record AuditFiles(Path markdown, Path csv) {
    }
}
