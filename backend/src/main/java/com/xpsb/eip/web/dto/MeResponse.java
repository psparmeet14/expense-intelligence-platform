package com.xpsb.eip.web.dto;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * Identity payload for {@code GET /api/auth/me} and the login success handler.
 * {@code role} is the bare name ("OWNER"/"DEMO") — the {@code ROLE_} prefix is a
 * server-side convention the client shouldn't have to know about.
 * {@code loginRequired} distinguishes a real session (show identity + logout in the
 * UI) from the synthetic dev identity (security off — no session to log out of).
 * {@code demoLogin} (Phase 9) tells an anonymous visitor the server offers one-click demo
 * sign-in, so the login page shows the "Try the demo" button only when it will work.
 */
public record MeResponse(boolean authenticated, String username, String role, boolean loginRequired,
                         boolean demoLogin) {

    public static MeResponse anonymous(boolean demoLogin) {
        return new MeResponse(false, null, null, true, demoLogin);
    }

    /** Dev identity when the security toggle is off — the UI never shows a login. */
    public static MeResponse syntheticOwner() {
        return new MeResponse(true, "owner", "OWNER", false, false);
    }

    public static MeResponse of(Authentication authentication) {
        String role = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .findFirst()
                .orElse(null);
        return new MeResponse(true, authentication.getName(), role, true, false);
    }
}
