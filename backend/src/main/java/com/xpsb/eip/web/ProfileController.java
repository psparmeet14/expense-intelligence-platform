package com.xpsb.eip.web;

import com.xpsb.eip.profile.ProfileService;
import com.xpsb.eip.web.dto.ProfileResponse;
import com.xpsb.eip.web.dto.ProfileUpdateRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The single user profile (Phase 7). GET is demo-readable (the demo only ever holds a synthetic
 * profile); PATCH is owner-only (see SecurityConfig) and optimistic-locked in ProfileService.
 */
@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    private final ProfileService profiles;

    public ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public ProfileResponse get() {
        return ProfileResponse.of(profiles.get());
    }

    @PatchMapping
    public ProfileResponse update(@RequestBody ProfileUpdateRequest request) {
        return ProfileResponse.of(profiles.update(request));
    }
}
