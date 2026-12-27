package com.xpsb.eip.web;

import com.xpsb.eip.entry.EntryChangeService;
import com.xpsb.eip.ledger.PastEntries;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * What the add form and the "behind" banner need beyond a single entry (Phase 13.4): the usuals, and
 * "Nothing since". The write is owner-only (SecurityConfig).
 */
@RestController
@RequestMapping("/api/entries")
public class EntryController {

    private final PastEntries past;
    private final EntryChangeService changes;

    public EntryController(PastEntries past, EntryChangeService changes) {
        this.past = past;
        this.changes = changes;
    }

    @GetMapping("/usuals")
    public List<PastEntries.Usual> usuals() {
        return past.usuals();
    }

    @PostMapping("/caught-up")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void caughtUp() {
        changes.caughtUp();
    }
}
