package com.xpsb.eip.web;

import com.xpsb.eip.query.NlQueryResult;
import com.xpsb.eip.query.NlQueryService;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ServiceUnavailableException;
import com.xpsb.eip.web.dto.QueryRequest;
import com.xpsb.eip.web.dto.QueryResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 4 — the natural-language query endpoint. Read-only: it orchestrates the same tested
 * read services the dashboard uses (via {@link NlQueryService} → tool-calling) and returns the
 * answer plus the tool trace. Availability tracks the LLM — {@link NlQueryService} exists only
 * under the live profile — so without it this 503s with an honest message rather than 500ing.
 *
 * <p>⚠ Pre-deploy gate: like the other AI/mutating endpoints this has NO authentication and
 * spends OpenAI tokens per call — localhost-only until auth is added (see db/README).
 */
@RestController
@RequestMapping("/api")
public class NlQueryController {

    private final ObjectProvider<NlQueryService> queryService;

    public NlQueryController(ObjectProvider<NlQueryService> queryService) {
        this.queryService = queryService;
    }

    @PostMapping("/query")
    public QueryResponse query(@RequestBody(required = false) QueryRequest request) {
        String question = request == null ? null : request.question();
        if (question == null || question.isBlank()) {
            throw new BadRequestException("question must not be blank");
        }
        NlQueryService service = queryService.getIfAvailable();
        if (service == null) {
            throw new ServiceUnavailableException(
                    "natural-language query needs the live profile (LLM). Boot with "
                            + "-Dspring-boot.run.profiles=live and OPENAI_API_KEY set.");
        }
        NlQueryResult result = service.answer(question.strip());
        return new QueryResponse(result.answer(), result.toolsUsed());
    }
}
