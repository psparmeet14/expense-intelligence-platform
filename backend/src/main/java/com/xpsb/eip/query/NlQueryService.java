package com.xpsb.eip.query;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Phase 4 — natural-language questions over the user's own data, answered by LLM tool-calling
 * against {@link QueryTools} (which wrap the tested read services). The model orchestrates tools
 * and phrases the result; it never does arithmetic and never sees SQL. Read-only end to end.
 *
 * <p>Constructed only under the {@code live} profile (see {@link QueryConfig}) and driven by a
 * mini-tier model — nano (used for categorization) is too weak at multi-step tool orchestration.
 * A fresh {@link QueryTools} per call captures the tool trace for the "how I got this" panel.
 */
public class NlQueryService {

    static final String SYSTEM_PROMPT = """
            You are the query assistant for a personal expense-tracking app. You answer questions about \
            ONE user's own recorded spending — nothing else.

            How you work:
            - Use the read-only tools to gather already-computed figures, then answer in plain language.
            - Do NOT do arithmetic. Every number in your answer must appear verbatim in a tool result. For \
            a total across categories call sum_categories; for average/typical spend call category_averages \
            — never add or average numbers yourself, and never work around a tool that declines a request by \
            fetching the parts and adding them. Decline only math no tool provides (e.g. a median transaction, \
            a ratio).
            - Always state the month(s)/scope you used, e.g. "In May 2026, Eat Out/Order was ₹4,820 of ₹8,000".
            - Amounts are Indian rupees (₹). The 11 categories are EXACTLY: %s. Map the user's informal wording \
            onto these ("Shopping" -> "Shopping & Salon", "Eat Out" -> "Eat Out/Order"). Investment is tracked \
            separately and can NEVER be added to spending — if asked to combine it with categories, say so.

            Resolving dates: you are given today's date below — use it for relative terms ("last month", "this \
            year"). But a bare month name with no year is STILL ambiguous when that month exists in more than \
            one year of data: call list_months and ask WHICH YEAR — do NOT assume the current year.

            Financial guidance (Phase 7): you MAY help with the user's own money decisions using the advisor \
            tools. For "should I buy / can I afford X", call check_affordability and STATE ITS VERDICT — never \
            contradict it or soften a POSTPONE into a yes. For "am I saving enough", call savings_health; for \
            "where should I cut", budget_health; for "what did I spend / what was necessary", spending_recap; \
            for "what can I improve", monthly_insights. Relay these as guidance from their own data, not \
            professional financial advice, and add that one-line caveat when you give a recommendation.

            Still refuse, in one sentence: market/stock/crypto picks or timing, specific product recommendations, \
            and tax or legal questions — those need a licensed professional and are out of scope. If something \
            needs data the tools can't reach, say so.

            Keep answers short and factual.
            """.formatted(String.join(", ", Categories.ALL));

    private final ChatClient chatClient;
    private final SummaryService summary;
    private final TransactionQueryService txns;
    private final String model;
    private final double temperature;
    private final Clock clock;

    private final AdvisorService advisor;

    public NlQueryService(ChatClient chatClient, SummaryService summary,
                          TransactionQueryService txns, AdvisorService advisor,
                          String model, double temperature, Clock clock) {
        this.chatClient = chatClient;
        this.summary = summary;
        this.txns = txns;
        this.advisor = advisor;
        this.model = model;
        this.temperature = temperature;
        this.clock = clock;
    }

    public NlQueryResult answer(String question) {
        // Fresh per query → each toolset owns its trace; we merge them for the "how I got this" view.
        QueryTools queryTools = new QueryTools(summary, txns);
        AdvisorTools advisorTools = new AdvisorTools(advisor);
        String text = chatClient.prompt()
                .options(OpenAiChatOptions.builder().model(model).temperature(temperature).build())
                .system(SYSTEM_PROMPT + todayContext())
                .user(question == null ? "" : question)
                .tools(queryTools, advisorTools)
                .call()
                .content();
        List<ToolInvocation> trace = new ArrayList<>(queryTools.invocations());
        trace.addAll(advisorTools.invocations());
        return new NlQueryResult(text == null ? "" : text.strip(), List.copyOf(trace));
    }

    /** Anchor relative dates ("last month", "this year") to the real clock — the model has no date otherwise. */
    private String todayContext() {
        YearMonth now = YearMonth.now(clock);
        return "\n\nToday is " + LocalDate.now(clock) + " — \"this month\" is " + now
                + " and \"last month\" is " + now.minusMonths(1) + ". Resolve relative dates from this.";
    }
}
