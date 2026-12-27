package com.xpsb.eip.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The {@code home} profile (Phase 13.4 part B): the copy the owner uses every day, on the Mac and the
 * phone. Started for real, and restarted, because what matters is what survives a restart. Requests
 * look like Tailscale's: plain HTTP from this computer, marked as having arrived over HTTPS.
 */
@Testcontainers
class HomeModeIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final String HASH = "{bcrypt}" + new BCryptPasswordEncoder(10).encode("invented-password");
    private static final String OTHER_HASH = "{bcrypt}" + new BCryptPasswordEncoder(10).encode("another-password");
    private static final String KEY = "0123456789abcdef0123456789abcdef";
    private static final String THIRTY_DAYS = "Max-Age=2592000";

    private ConfigurableApplicationContext app;

    @AfterEach
    void stop() {
        if (app != null) {
            app.close();
        }
    }

    // --- pages and figures --------------------------------------------------------

    @Test
    void pagesOpenWithoutASignIn_andNothingElseDoes() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();

        for (String page : List.of("/", "/index.html", "/assets/app.js", "/icons/icon.png", "/manifest.webmanifest", "/sw.js")) {
            assertThat(phone.get(page).statusCode()).as(page).isEqualTo(200);
        }
        assertThat(phone.get("/").body()).contains("the invented page");
        assertThat(phone.get("/manifest.webmanifest").headers().firstValue("Content-Type")).contains("application/manifest+json");

        for (String path : List.of("/api/months", "/api/transactions?month=2026-12&category=Bills", "/api/taxonomy",
                "/api/entries/usuals", "/api/salary", "/application-home.yml", "/actuator", "/error", "/anything")) {
            assertThat(phone.get(path).statusCode()).as(path).isEqualTo(401);
        }
    }

    // --- staying signed in --------------------------------------------------------

    @Test
    void aSignedInDevice_staysSignedInAcrossARestart_forThirtyDays() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        HttpResponse<String> signedIn = phone.signIn("invented-password");
        assertThat(signedIn.statusCode()).isEqualTo(200);
        assertThat(signedIn.body()).contains("\"role\":\"OWNER\"");

        String remember = setCookie(signedIn, "remember-me");
        assertThat(remember).contains(THIRTY_DAYS, "HttpOnly", "Secure", "SameSite=Lax");
        assertThat(setCookie(signedIn, "JSESSIONID")).contains("HttpOnly", "Secure", "SameSite=Lax");

        app.close();
        start(HASH, KEY);
        assertThat(phone.get("/api/auth/me").body()).contains("\"authenticated\":true", "\"role\":\"OWNER\"");
        assertThat(phone.get("/api/months").statusCode()).isEqualTo(200);
    }

    @Test
    void theFirstRequestAfterARestart_canBeTheOneThatAddsAnExpense() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        phone.signIn("invented-password");
        app.close();
        start(HASH, KEY);

        assertThat(phone.post("/api/transactions", "application/json",
                "{\"date\":\"2026-12-01\",\"amount\":37,\"txnType\":\"expense\",\"category\":\"Eat Out/Order\"}").statusCode())
                .isEqualTo(201);
    }

    @Test
    void anotherPassword_signsEveryDeviceOut() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        phone.signIn("invented-password");
        app.close();

        start(OTHER_HASH, KEY);
        assertThat(phone.get("/api/months").statusCode()).isEqualTo(401);
    }

    @Test
    void loggingOut_forgetsTheDevice() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        phone.signIn("invented-password");
        assertThat(phone.post("/api/auth/logout", "application/json", "").statusCode()).isEqualTo(204);

        assertThat(phone.cookies).doesNotContainKeys("remember-me", "JSESSIONID");
        assertThat(phone.get("/api/months").statusCode()).isEqualTo(401);
    }

    // --- what a phone's waiting list hears ----------------------------------------

    @Test
    void anErrorIsNotMistakenForASignOut() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        phone.signIn("invented-password");

        String withNul = "{\"date\":\"2026-12-01\",\"amount\":37,\"txnType\":\"expense\",\"category\":\"Eat Out/Order\","
                + "\"description\":\"cof\\u0000fee\"}";                 // the database can't store it
        assertThat(phone.post("/api/transactions", "application/json", withNul).statusCode()).isEqualTo(500);
        assertThat(phone.post("/api/transactions", "application/json", "{not json").statusCode()).isEqualTo(400);

        phone.cookies.remove("JSESSIONID");                               // a remembered device, without a session
        HttpResponse<String> remembered = phone.post("/api/transactions", "application/json", withNul);
        assertThat(remembered.statusCode()).isEqualTo(500);
        assertThat(remembered.body()).doesNotContain("Exception", "0x00");
        assertThat(new Browser().get("/error").statusCode()).isEqualTo(401);
    }

    @Test
    void anExpenseDeletedOnTheMac_isGone_whenThePhoneSendsItAgain() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        phone.signIn("invented-password");
        String id = "0b9a3c52-7d5e-4f0c-9a55-3f1f4d1f2a10";
        String coffee = "{\"id\":\"" + id + "\",\"date\":\"2026-12-01\",\"amount\":37,\"txnType\":\"expense\","
                + "\"category\":\"Eat Out/Order\"}";
        assertThat(phone.post("/api/transactions", "application/json", coffee).statusCode()).isEqualTo(201);
        assertThat(phone.post("/api/transactions/" + id + "/delete", "application/json", "{\"version\":0}").statusCode())
                .isEqualTo(204);

        assertThat(phone.post("/api/transactions", "application/json", coffee).statusCode()).isEqualTo(410);
        assertThat(phone.get("/api/transactions/" + id).statusCode()).isEqualTo(404);
    }

    // --- who can sign in, and from where ------------------------------------------

    @Test
    void onlyTheOwnerExists_andWritesNeedTheToken() throws Exception {
        start(HASH, KEY);
        Browser phone = new Browser();
        assertThat(phone.signIn("wrong").statusCode()).isEqualTo(401);
        assertThat(phone.get("/api/auth/me").body()).contains("\"demoLogin\":false");
        assertThat(phone.post("/api/auth/demo", "application/json", "").statusCode()).isNotEqualTo(200);
        assertThat(phone.signIn("demo", "demo").statusCode()).isEqualTo(401);

        phone.signIn("invented-password");
        phone.sendToken = false;
        assertThat(phone.post("/api/entries/caught-up", "application/json", "").statusCode()).isEqualTo(403);
    }

    @Test
    void itListensOnThisComputerOnly() {
        start(HASH, KEY);
        assertThat(app.getEnvironment().getProperty("server.address")).isEqualTo("127.0.0.1");
    }

    @Test
    void withoutAKeyForRememberedDevices_itDoesNotStart() {
        assertThatThrownBy(() -> start(HASH, "")).hasStackTraceContaining("EIP_REMEMBER_KEY");
    }

    @Test
    void thePublicDemo_stillNeedsItsOwnAccount_andRemembersNoOne() throws Exception {
        assertThatThrownBy(() -> start("secure", HASH, "")).hasStackTraceContaining("EIP_DEMO_PASSWORD_HASH");

        start("secure", HASH, KEY, "--EIP_DEMO_PASSWORD_HASH=" + OTHER_HASH,
                "--server.forward-headers-strategy=framework");      // as its compose file sets
        Browser visitor = new Browser();
        HttpResponse<String> signedIn = visitor.signIn("demo", "another-password");
        assertThat(signedIn.body()).contains("\"role\":\"DEMO\"");
        assertThat(visitor.cookies).doesNotContainKey("remember-me");
        assertThat(visitor.get("/").statusCode()).isEqualTo(403);      // its pages come from Caddy
    }

    // ----------------------------------------------------------------- helpers

    private void start(String ownerHash, String rememberKey) {
        start("home", ownerHash, rememberKey);
    }

    private void start(String profile, String ownerHash, String rememberKey, String... more) {
        List<String> args = new ArrayList<>(List.of("--server.port=0", "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.web.resources.static-locations=" + pages().toUri(),
                "--EIP_OWNER_PASSWORD_HASH=" + ownerHash, "--EIP_REMEMBER_KEY=" + rememberKey));
        args.addAll(List.of(more));
        app = new SpringApplicationBuilder(com.xpsb.eip.EipApplication.class)
                .web(WebApplicationType.SERVLET)
                .profiles(profile)
                .run(args.toArray(String[]::new));
    }

    /** Stand-ins for the built dashboard, which the installed copy carries inside it. */
    private static Path pages() {
        try {
            Path root = Files.createTempDirectory("eip-pages");
            for (String file : List.of("index.html", "assets/app.js", "icons/icon.png", "manifest.webmanifest", "sw.js")) {
                Path path = root.resolve(file);
                Files.createDirectories(path.getParent());
                Files.writeString(path, "the invented page");
                path.toFile().deleteOnExit();
            }
            return root;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String setCookie(HttpResponse<?> response, String name) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith(name + "=") && !c.startsWith(name + "=;"))
                .reduce((first, last) -> last).orElse("no " + name + " cookie");
    }

    /** A browser that keeps its cookies by hand: they're for HTTPS only, and the test speaks HTTP. */
    private final class Browser {

        final Map<String, String> cookies = new LinkedHashMap<>();
        boolean sendToken = true;
        private final HttpClient http = HttpClient.newHttpClient();

        HttpResponse<String> get(String path) throws Exception {
            return send(request(path).GET());
        }

        HttpResponse<String> post(String path, String type, String body) throws Exception {
            HttpRequest.Builder request = request(path).header("Content-Type", type)
                    .header("Origin", "https://home-mac.example.ts.net")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (sendToken && cookies.containsKey("XSRF-TOKEN")) {
                request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
            }
            return send(request);
        }

        HttpResponse<String> signIn(String password) throws Exception {
            return signIn("owner", password);
        }

        HttpResponse<String> signIn(String user, String password) throws Exception {
            get("/api/auth/me");
            return post("/api/auth/login", "application/x-www-form-urlencoded", "username=" + user + "&password=" + password);
        }

        private HttpRequest.Builder request(String path) {
            int port = ((ServletWebServerApplicationContext) app).getWebServer().getPort();
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "home-mac.example.ts.net");
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookies.entrySet().stream()
                        .map(c -> c.getKey() + "=" + c.getValue()).collect(Collectors.joining("; ")));
            }
            return request;
        }

        private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            for (String cookie : response.headers().allValues("Set-Cookie")) {
                List<String> parts = new ArrayList<>(Arrays.asList(cookie.split(";")));
                String[] pair = parts.get(0).split("=", 2);
                if (pair[1].isEmpty() || cookie.contains("Max-Age=0")) {
                    cookies.remove(pair[0]);
                } else {
                    cookies.put(pair[0], pair[1]);
                }
            }
            return response;
        }
    }
}
