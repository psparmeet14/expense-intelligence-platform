package com.xpsb.eip.web;

import com.xpsb.eip.web.dto.MeResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Who-am-I endpoint the SPA calls on mount ({@code permitAll}, always 200 — the client
 * never handles a 401 here, it just branches on {@code authenticated}). That first GET
 * is also what plants the {@code XSRF-TOKEN} cookie the login POST needs.
 *
 * <p>Login and logout have no methods here — they are handled inside the security
 * filter chain ({@code /api/auth/login}, {@code /api/auth/logout}, and the opt-in
 * {@code /api/auth/demo} one-click sign-in; see SecurityConfig).
 *
 * <p>With the toggle off there is no authentication at all, so this returns a synthetic
 * owner identity: the dev UI stays login-free with full write access, unchanged.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final boolean securityEnabled;
    private final boolean demoLogin;

    public AuthController(@Value("${eip.security.enabled:false}") boolean securityEnabled,
                          @Value("${eip.security.demo-login:false}") boolean demoLogin) {
        this.securityEnabled = securityEnabled;
        this.demoLogin = demoLogin;
    }

    @GetMapping("/me")
    public MeResponse me(Authentication authentication) {
        if (!securityEnabled) {
            return MeResponse.syntheticOwner();
        }
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken) {
            return MeResponse.anonymous(demoLogin);
        }
        return MeResponse.of(authentication);
    }
}
