package com.xpsb.eip.web;

import com.xpsb.eip.suggest.SuggestResult;
import com.xpsb.eip.suggest.SuggestService;
import com.xpsb.eip.web.dto.SuggestRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Live categorization suggestion (Phase 3) — read-only. Always 200: rule/LLM ranked
 * suggestions when available, or an empty result the UI treats as "stay manual". A miss
 * or an LLM failure never becomes an error (spec invariant 3). The write happens only via
 * POST /api/transactions with the human's final choice.
 */
@RestController
@RequestMapping("/api")
public class SuggestController {

    private final SuggestService suggestService;

    public SuggestController(SuggestService suggestService) {
        this.suggestService = suggestService;
    }

    @PostMapping("/categorization/suggest")
    public SuggestResult suggest(@RequestBody SuggestRequest request) {
        return suggestService.suggest(request.description());
    }
}
