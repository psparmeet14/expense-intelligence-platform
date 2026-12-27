package com.xpsb.eip.web;

import com.xpsb.eip.review.ReviewService;
import com.xpsb.eip.review.ReviewService.Group;
import com.xpsb.eip.review.ReviewService.Name;
import com.xpsb.eip.review.ReviewService.Ref;
import com.xpsb.eip.review.ReviewService.Saved;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The review endpoints' shapes and status codes (Phase 13.4 part C). Service mocked. */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(ReviewController.class)
class ReviewControllerContractTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String ENTRIES = "\"entries\":[{\"id\":\"" + ID + "\",\"version\":3}]";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReviewService reviewService;

    private org.springframework.test.web.servlet.ResultActions send(String path, String body) throws Exception {
        return mvc.perform(post("/api/review/" + path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void groups_nameTheEntriesAndTheirVersions() throws Exception {
        when(reviewService.groups()).thenReturn(List.of(new Group("Transport", "Ride-hailing", false, 1, List.of(
                new Name("station drop", LocalDate.of(2026, 12, 4), new BigDecimal("37.00"), List.of(new Ref(ID, 3L)))))));

        mvc.perform(get("/api/review/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("Transport"))
                .andExpect(jsonPath("$[0].subcategory").value("Ride-hailing"))
                .andExpect(jsonPath("$[0].needsChoice").value(false))
                .andExpect(jsonPath("$[0].count").value(1))
                .andExpect(jsonPath("$[0].names[0].label").value("station drop"))
                .andExpect(jsonPath("$[0].names[0].lastDate").value("2026-12-04"))
                .andExpect(jsonPath("$[0].names[0].lastAmount").value(37.00))
                .andExpect(jsonPath("$[0].names[0].entries[0].id").value(ID.toString()))
                .andExpect(jsonPath("$[0].names[0].entries[0].version").value(3));
    }

    @Test
    void chooseAndAccept_sayHowManyWereSavedAndLeft() throws Exception {
        when(reviewService.choose(List.of(new Ref(ID, 3L)), "Ride-hailing")).thenReturn(new Saved(1, 0));
        when(reviewService.accept(List.of(new Ref(ID, 3L)))).thenReturn(new Saved(0, 1));

        send("choose", "{" + ENTRIES + ",\"subcategory\":\"Ride-hailing\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(1)).andExpect(jsonPath("$.left").value(0));
        send("accept", "{" + ENTRIES + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(0)).andExpect(jsonPath("$.left").value(1));
    }

    @Test
    void refusals_areAProblemDetail() throws Exception {
        when(reviewService.choose(any(), eq("Rent"))).thenThrow(new UnprocessableException("'Rent' is not a subcategory of Transport"));
        when(reviewService.accept(any())).thenThrow(new BadRequestException("entries are required"));

        send("choose", "{" + ENTRIES + ",\"subcategory\":\"Rent\"}").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("'Rent' is not a subcategory of Transport"));
        send("accept", "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("entries are required"));
        send("accept", "{\"entries\":[{\"id\":\"not-an-id\",\"version\":0}]}").andExpect(status().isBadRequest());
    }

    @Test
    void taxonomy_returnsCategoryToChildrenMap() throws Exception {
        when(reviewService.taxonomy()).thenReturn(Map.of(
                "Rent", List.of(),
                "Bills", List.of("Insurance", "Other", "Subscriptions")));

        mvc.perform(get("/api/taxonomy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Bills[0]").value("Insurance"))
                .andExpect(jsonPath("$.Rent").isEmpty());
    }
}
