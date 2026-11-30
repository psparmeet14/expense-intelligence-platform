package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.categorization.Categories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuditReportWriterTest {

    private final AuditReportWriter writer = new AuditReportWriter();

    private AuditRun sampleRun() {
        List<AuditItem> items = List.of(
                new AuditItem("txn-11111111-aaaa", "grocery, milk", "Groceries", "Groceries", new BigDecimal("0.90")),
                new AuditItem("txn-22222222-bbbb", "electricity bill", "Bills", "Utilities", new BigDecimal("0.40")),
                new AuditItem("txn-33333333-cccc", "weird \"thing\"", "Home", Categories.INVALID, new BigDecimal("0.10")));
        return new AuditRun(items, AuditMetrics.compute(items));
    }

    @Test
    void markdownHasHeaderAndAllFiveSections() {
        AuditRunInfo info = new AuditRunInfo(Instant.parse("2026-07-06T10:15:30Z"), "gpt-4.1-nano", 3);

        String md = writer.renderMarkdown(sampleRun().report(), info);

        assertThat(md).contains("# Blind Categorization Audit");
        assertThat(md).contains("Model: gpt-4.1-nano");
        assertThat(md).contains("Rows audited: 3");
        assertThat(md).contains("Limit: 3");
        assertThat(md).contains("no transactions were modified");
        // the five required sections
        assertThat(md).contains("## 1. Overall accuracy");
        assertThat(md).contains("## 2. Per-category precision / recall");
        assertThat(md).contains("## 3. Confusion matrix");
        assertThat(md).contains("## 4. Accuracy by confidence bucket");
        assertThat(md).contains("## 5. Misclassified");
        // out-of-set prediction surfaced (invalid count + confusion column + misclassified row)
        assertThat(md).contains("Invalid (out-of-set) predictions: 1");
        assertThat(md).contains(Categories.INVALID);
    }

    @Test
    void limitRendersAsNoneWhenNull() {
        AuditRunInfo info = new AuditRunInfo(Instant.parse("2026-07-06T10:15:30Z"), "gpt-4.1-nano", null);
        assertThat(writer.renderMarkdown(sampleRun().report(), info)).contains("Limit: none");
    }

    @Test
    void csvHasHeaderAndEscapesCommasAndQuotes() {
        String csv = writer.renderCsv(sampleRun().items());

        assertThat(csv.split("\n")[0])
                .isEqualTo("txn_id,description,actual,predicted,confidence,correct");
        assertThat(csv).contains("\"grocery, milk\"");          // comma → quoted
        assertThat(csv).contains("\"weird \"\"thing\"\"\"");    // embedded quote → doubled
        assertThat(csv).contains(",Groceries,Groceries,0.90,true");
        assertThat(csv).contains(",Bills,Utilities,0.40,false");
    }

    @Test
    void writeCreatesBothTimestampedFiles(@TempDir Path dir) throws IOException {
        AuditRunInfo info = new AuditRunInfo(Instant.parse("2026-07-06T10:15:30Z"), "gpt-4.1-nano", 3);

        AuditReportWriter.AuditFiles files = writer.write(dir, sampleRun(), info);

        assertThat(files.markdown().getFileName()).hasToString("audit-20260706-101530.md");
        assertThat(files.csv().getFileName()).hasToString("audit-20260706-101530.csv");
        assertThat(Files.readString(files.markdown())).contains("## 1. Overall accuracy");
        assertThat(Files.readString(files.csv())).startsWith("txn_id,description");
    }
}
