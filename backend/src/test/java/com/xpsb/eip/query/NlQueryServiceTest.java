package com.xpsb.eip.query;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Orchestration contract, no live API: mock the ChatClient fluent chain and assert the
 * request is shaped right — mini model applied, closed tool set registered, guardrails in the
 * system prompt — and the model's content flows back out. Correctness of actual tool selection
 * is the golden-set eval's job (live), not this test's.
 */
class NlQueryServiceTest {

    private ChatClient.ChatClientRequestSpec request;
    private ChatClient.CallResponseSpec response;
    private NlQueryService service;

    @BeforeEach
    void setUp() {
        ChatClient chatClient = mock(ChatClient.class);
        request = mock(ChatClient.ChatClientRequestSpec.class);
        response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(request.options(any())).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.tools(any(), any())).thenReturn(request);   // query + advisor toolsets
        when(request.call()).thenReturn(response);
        service = new NlQueryService(chatClient, mock(SummaryService.class),
                mock(TransactionQueryService.class), mock(AdvisorService.class), "gpt-4.1-mini", 0.0,
                java.time.Clock.systemDefaultZone());
    }

    @Test
    void answer_returnsModelContent_appliesMiniModel_registersQueryTools() {
        when(response.content()).thenReturn("In May 2026, Groceries was ₹4,260.");

        NlQueryResult result = service.answer("how much on groceries in may 2026?");

        assertThat(result.answer()).isEqualTo("In May 2026, Groceries was ₹4,260.");

        ArgumentCaptor<OpenAiChatOptions> opts = ArgumentCaptor.forClass(OpenAiChatOptions.class);
        verify(request).options(opts.capture());
        assertThat(opts.getValue().getModel()).isEqualTo("gpt-4.1-mini");   // mini-tier, not nano

        verify(request).tools(any(QueryTools.class), any(AdvisorTools.class));   // both closed tool sets registered
    }

    @Test
    void systemPrompt_encodesTheGuardrails() {
        when(response.content()).thenReturn("ok");
        service.answer("hi");

        ArgumentCaptor<String> sys = ArgumentCaptor.forClass(String.class);
        verify(request).system(sys.capture());
        String p = sys.getValue().toLowerCase();
        assertThat(p).contains("arithmetic");     // no-math rule
        assertThat(p).contains("check_affordability");  // advisor tools enabled
        assertThat(p).contains("professional");   // market/stock/tax still refused
        assertThat(p).contains("list_months");    // ambiguous-month clarify
    }

    @Test
    void nullContent_becomesEmptyAnswer() {
        when(response.content()).thenReturn(null);
        assertThat(service.answer("x").answer()).isEmpty();
    }
}
