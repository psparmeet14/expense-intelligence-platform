package com.xpsb.eip.web;

import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.web.dto.SetAsideRequest;
import com.xpsb.eip.web.dto.SetAsidesResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Set-asides (Phase 13.3). GET is demo-readable; every write is owner-only (SecurityConfig).
 * Each write answers with the whole list, so the page re-renders from one response. Closing is
 * a POST, so the browser needs no DELETE (and CorsConfig no new method).
 */
@RestController
@RequestMapping("/api/set-asides")
public class SetAsideController {

    private final SetAsideService setAsides;

    public SetAsideController(SetAsideService setAsides) {
        this.setAsides = setAsides;
    }

    @GetMapping
    public SetAsidesResponse list() {
        return SetAsidesResponse.of(setAsides.overview());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SetAsidesResponse create(@RequestBody SetAsideRequest request) {
        return SetAsidesResponse.of(setAsides.create(draft(request)));
    }

    /** Name and target change at once; the monthly amount from the current month on. */
    @PutMapping("/{id}")
    public SetAsidesResponse change(@PathVariable("id") Long id, @RequestBody SetAsideRequest request) {
        return SetAsidesResponse.of(setAsides.change(id, draft(request)));
    }

    @PostMapping("/{id}/close")
    public SetAsidesResponse close(@PathVariable("id") Long id) {
        return SetAsidesResponse.of(setAsides.close(id));
    }

    private static SetAsideService.Draft draft(SetAsideRequest r) {
        return new SetAsideService.Draft(r.name(), r.monthlyAmount(), r.target());
    }
}
