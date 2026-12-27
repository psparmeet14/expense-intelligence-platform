package com.xpsb.eip.web;

import com.xpsb.eip.review.ReviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Reviewing suggested subcategories, a group at a time (Phase 13.4 part C). Reading is open to
 * anyone signed in; the two writes are the owner's (see {@code SecurityConfig}). Every rule is
 * enforced in {@link ReviewService}, never here.
 */
@RestController
@RequestMapping("/api")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    public record ChooseRequest(List<ReviewService.Ref> entries, String subcategory) {}

    public record AcceptRequest(List<ReviewService.Ref> entries) {}

    @GetMapping("/review/groups")
    public List<ReviewService.Group> groups() {
        return reviewService.groups();
    }

    @PostMapping("/review/choose")
    public ReviewService.Saved choose(@RequestBody ChooseRequest request) {
        return reviewService.choose(request.entries(), request.subcategory());
    }

    @PostMapping("/review/accept")
    public ReviewService.Saved accept(@RequestBody AcceptRequest request) {
        return reviewService.accept(request.entries());
    }

    /** The closed taxonomy (category → valid children) for the UI's dropdowns. */
    @GetMapping("/taxonomy")
    public Map<String, List<String>> taxonomy() {
        return reviewService.taxonomy();
    }
}
