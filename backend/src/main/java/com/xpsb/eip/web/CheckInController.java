package com.xpsb.eip.web;

import com.xpsb.eip.checkin.CheckInService;
import com.xpsb.eip.checkin.WrapUpService;
import com.xpsb.eip.web.dto.CheckInDoneRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/**
 * The card at the top of Home, and a past month's wrap-up in Insights (Phase 13.4 part D). Both reads
 * are open to the demo; marking a card done is owner-only (SecurityConfig).
 */
@RestController
@RequestMapping("/api")
public class CheckInController {

    private final CheckInService checkIns;
    private final WrapUpService wrapUps;

    public CheckInController(CheckInService checkIns, WrapUpService wrapUps) {
        this.checkIns = checkIns;
        this.wrapUps = wrapUps;
    }

    @GetMapping("/check-in")
    public CheckInService.Card card() {
        return checkIns.card();
    }

    @PostMapping("/check-in/done")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void done(@RequestBody CheckInDoneRequest request) {
        checkIns.done(request.kind(), request.start());
    }

    @GetMapping("/wrap-up")
    public WrapUpService.WrapUp wrapUp(@RequestParam("month") YearMonth month) {
        return wrapUps.of(month);
    }
}
