package com.xpsb.eip.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 4 golden-set eval — the same trust-but-verify discipline the categorizer got. Runs the
 * real {@link NlQueryService} (live model + tools) against the LIVE reconciled DB and checks each
 * answer contains the known figure. Manual, not CI: tagged {@code eval} (excluded from the normal
 * suite, see pom), gated on {@code OPENAI_API_KEY}, and it spends tokens + needs the running DB.
 *
 * <p>Run: {@code ./mvnw test -Dgroups=eval -Deip.excludedGroups=}
 *
 * <p>Which set (Phase 9): by default the committed set over the SYNTHETIC demo dataset — point the
 * app at a DB loaded with only {@code examples/demo} ({@code EIP_DB_NAME=...}). Set
 * {@code EIP_GOLDEN_QUERIES=/path/to/set.json} to run another set, e.g. one over private real data
 * kept outside this repo.
 *
 * <p>Passing bar (spec): ≥ 18/20. Misses are printed with the expected/actual so they can be
 * analysed (a prompt/model regression, or ground truth that moved after a data reload).
 */
@Tag("eval")
@SpringBootTest
@ActiveProfiles("live")
@EnabledIfEnvironmentVariable(named = "OPENAI_API_KEY", matches = ".+")
class NlQueryGoldenEvalTest {

    private static final int PASS_THRESHOLD = 18;   // spec: >= 18/20

    @Autowired
    private NlQueryService query;

    @Test
    void answersMatchReconciledGroundTruth() throws Exception {
        String override = System.getenv("EIP_GOLDEN_QUERIES");
        Resource set = override != null && !override.isBlank()
                ? new FileSystemResource(override)
                : new ClassPathResource("eval/golden-queries.json");
        JsonNode cases = new ObjectMapper().readTree(set.getInputStream()).get("cases");

        List<String> misses = new ArrayList<>();
        int pass = 0;
        for (JsonNode c : cases) {
            String question = c.get("question").asText();
            List<String> anyOf = new ArrayList<>();
            c.get("anyOf").forEach(n -> anyOf.add(normalize(n.asText())));

            String answer = normalize(query.answer(question).answer());
            if (anyOf.stream().anyMatch(answer::contains)) {
                pass++;
            } else {
                misses.add("Q: " + question + "\n     expected any of " + anyOf + "\n     got: " + answer);
            }
        }

        int total = cases.size();
        System.out.printf("%n=== NL golden eval: %d/%d passed (threshold %d) ===%n", pass, total, PASS_THRESHOLD);
        misses.forEach(m -> System.out.println("MISS " + m));

        assertThat(pass)
                .as("golden-set answers containing the reconciled figure (misses printed above)")
                .isGreaterThanOrEqualTo(PASS_THRESHOLD);
    }

    /** Match the way a human reads the answer: case-insensitive, ₹ and thousands separators ignored. */
    private static String normalize(String s) {
        return s == null ? "" : s.toLowerCase().replace("₹", "").replace(",", "").strip();
    }
}
