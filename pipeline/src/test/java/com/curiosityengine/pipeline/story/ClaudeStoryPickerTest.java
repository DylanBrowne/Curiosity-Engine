package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.http.Headers;
import com.anthropic.errors.UnexpectedStatusCodeException;
import com.curiosityengine.pipeline.raw.Hashing;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The picker, with the real SDK client talking to a fake server on this machine. No client here reads the environment:
 * each has the fake server's address and a made-up key, so nothing can reach the Claude API.
 */
class ClaudeStoryPickerTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String PICK = "{\"why\": \"a fire\", \"destination\": true, \"sentence\": 2}";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private volatile int status = 200;
    private volatile String body = message("end_turn", PICK);
    private volatile long delayMs;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] reply = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    // --- the request -----------------------------------------------------------------------------

    @Test
    void sendsTheSentencesNumberedFromOne() throws Exception {
        picker().ask(target("A museum in Tacoma"));

        assertThat(paths).containsExactly("/v1/messages");
        JsonNode request = request();
        assertThat(request.get("messages").size()).isEqualTo(1);
        assertThat(request.at("/messages/0/role").asString()).isEqualTo("user");
        assertThat(request.at("/messages/0/content").asString()).isEqualTo("""
                Name: Old Mill
                Description: A museum in Tacoma
                Sentences:
                1. It opened in 1900.
                2. A fire ate the roof.""");
    }

    @Test
    void missingDescriptionIsWrittenAsNone() throws Exception {
        picker().ask(target(null));
        picker().ask(target(""));

        assertThat(requests).hasSize(2).allSatisfy(sent -> assertThat(
                MAPPER.readTree(sent).at("/messages/0/content").asString()).contains("\nDescription: none\n"));
    }

    @Test
    void asksForTheFixedAnswerFormat() throws Exception {
        ClaudeStoryPicker picker = picker();

        picker.ask(target(null));

        assertThat(picker.model()).isEqualTo("claude-haiku-5-5");
        assertThat(picker.promptVersion()).isEqualTo(1);
        JsonNode request = request();
        assertThat(request.propertyNames())
                .containsExactlyInAnyOrder("model", "max_tokens", "system", "messages", "output_config");
        assertThat(request.get("model").asString()).isEqualTo("claude-haiku-5-5");
        assertThat(request.get("max_tokens").asInt()).isEqualTo(2000);
        assertThat(request.get("output_config")).isEqualTo(MAPPER.readTree("""
                {"effort": "medium",
                 "format": {"type": "json_schema", "schema": {
                   "type": "object",
                   "properties": {
                     "why": {"type": "string"},
                     "destination": {"type": "boolean"},
                     "sentence": {"type": ["integer", "null"]}},
                   "required": ["why", "destination", "sentence"],
                   "additionalProperties": false}}}"""));
    }

    /** The model fills the fields in the order of the schema, so the reason comes before the verdict. */
    @Test
    void fieldsAreAskedForInTheTestedOrder() throws Exception {
        picker().ask(target(null));

        JsonNode schema = request().at("/output_config/format/schema");
        assertThat(new ArrayList<>(schema.get("properties").propertyNames()))
                .containsExactly("why", "destination", "sentence");
    }

    @Test
    void promptIsTheOneThatWasCompared() throws Exception {
        picker().ask(target(null));

        assertThat(Hashing.sha256(request().get("system").asString()))
                .isEqualTo("59dfe5cdbda652c5a0e3f2117e7f44a9aff05a176760fcac9765ff50c84a27ea");
    }

    // --- the reply -------------------------------------------------------------------------------

    @Test
    void returnsTheReplyAsReceived() throws Exception {
        assertThat(picker().ask(target(null))).isEqualTo(PICK);

        // Cut off: not repaired, AnswerCheck rejects it.
        body = message("max_tokens", "{\"why\": \"a fi");
        assertThat(picker().ask(target(null))).isEqualTo("{\"why\": \"a fi");
    }

    @Test
    void refusalIsAReply() throws Exception {
        body = refusal("{\"type\": \"refusal\", \"category\": \"bio\", \"explanation\": null}");
        String reply = picker().ask(target(null));

        assertThat(reply).isEqualTo("{\"refusal\":\"bio\"}");
        assertThat(AnswerCheck.check(reply, 2)).isInstanceOf(StoryAnswer.Rejected.class);

        body = refusal("null");
        assertThat(picker().ask(target(null))).isEqualTo("{\"refusal\":\"unknown\"}");
    }

    // --- no reply --------------------------------------------------------------------------------

    @Test
    void timeoutIsNoAnswer() {
        delayMs = 2000;
        ClaudeStoryPicker picker = picker(client().timeout(Duration.ofMillis(200)));

        assertThatThrownBy(() -> picker.ask(target(null))).isInstanceOf(StoryPicker.NoAnswerException.class);
    }

    @Test
    void lostConnectionIsNoAnswer() {
        ClaudeStoryPicker picker = picker();
        server.stop(0);

        assertThatThrownBy(() -> picker.ask(target(null))).isInstanceOf(StoryPicker.NoAnswerException.class);
    }

    @Test
    void overloadIsNoAnswer() {
        ClaudeStoryPicker picker = picker();
        for (int code : new int[] {408, 409, 429, 500, 503, 529}) {
            status = code;
            body = error("overloaded_error", "Overloaded");

            assertThatThrownBy(() -> picker.ask(target(null))).as("status %d", code)
                    .isInstanceOf(StoryPicker.NoAnswerException.class);
        }
    }

    // --- faults that would hit every place -------------------------------------------------------

    @Test
    void missingModelOrCredentialNamesTheFix() {
        status = 401;
        body = error("authentication_error", "invalid x-api-key");
        assertFailsNaming(picker(), "ant auth login", "ANTHROPIC_API_KEY");
        status = 403;
        assertFailsNaming(picker(), "ant auth login", "ANTHROPIC_API_KEY");
        // No credential at all: the SDK sends the request without one.
        status = 401;
        assertFailsNaming(picker(AnthropicOkHttpClient.builder().baseUrl(url()).maxRetries(0)),
                "ant auth login", "ANTHROPIC_API_KEY");

        status = 404;
        body = error("not_found_error", "model: claude-nothing");
        assertFailsNaming(picker(), "curiosity.stories.model");

        status = 400;
        body = error("invalid_request_error", "max_tokens: too large");
        assertFailsNaming(picker(), "400", "max_tokens: too large");
    }

    @Test
    void missingCreditNamesBilling() {
        status = 400;
        body = error("invalid_request_error", "Your credit balance is too low to access the Anthropic API.");

        assertFailsNaming(picker(), "billing", "Claude Console");
    }

    /** A signed-in profile whose token cannot be renewed: the sign-in endpoint says 400, not 401. */
    @Test
    void expiredSignInNamesTheFix() {
        UnexpectedStatusCodeException refused = UnexpectedStatusCodeException.builder()
                .statusCode(400)
                .headers(Headers.builder().build())
                .body(JsonValue.from(Map.of("error", "invalid_grant")))
                .build();

        assertThat(ClaudeStoryPicker.cannotWork(refused)).hasMessageContaining("ant auth login");
    }

    @Test
    void clientThatCannotBeMadeNamesTheFix() {
        ClaudeStoryPicker picker = new ClaudeStoryPicker("claude-haiku-5-5", () -> {
            throw new IllegalStateException("broken profile");
        });

        assertFailsNaming(picker, "ant auth login", "ANTHROPIC_API_KEY", "broken profile");
    }

    /**
     * The SDK refuses such a key with an exception of its own kind. Its message names the header and the position, not
     * the value, and no other part of what is thrown may show it either.
     */
    @Test
    void keyThatNoHeaderCanHoldNamesTheFixWithoutTheKey() {
        for (String key : new String[] {"made-up\nsecret", "made-up-s\u00e9cret"}) {
            ClaudeStoryPicker picker = picker(client().apiKey(key));

            assertThatThrownBy(() -> picker.ask(target(null))).isInstanceOf(IllegalStateException.class)
                    .hasMessageContainingAll("ant auth login", "ANTHROPIC_API_KEY")
                    .satisfies(e -> assertThat(stackTrace(e)).doesNotContain("made-up", "secret", "s\u00e9cret"));
        }
        assertThat(requests).isEmpty();
    }

    // --- off unless asked for --------------------------------------------------------------------

    /** The client is made at the first question, so no credential is read here. */
    @Test
    void pickerExistsOnlyWhileAModelIsSet() {
        // Without the environment's variables: one set for a real run must not decide what this test sees.
        ApplicationContextRunner context = new ApplicationContextRunner()
                .withInitializer(c -> c.getEnvironment().getPropertySources().remove("systemEnvironment"))
                .withUserConfiguration(ClaudeStoryPicker.class);

        context.run(without -> assertThat(without).doesNotHaveBean(StoryPicker.class));
        context.withPropertyValues("curiosity.stories.model=  ")
                .run(blank -> assertThat(blank).hasNotFailed().doesNotHaveBean(StoryPicker.class));
        context.withPropertyValues("curiosity.stories.model=claude-haiku-5-5")
                .run(set -> assertThat(set.getBean(StoryPicker.class).model()).isEqualTo("claude-haiku-5-5"));
    }

    // --- helpers ---------------------------------------------------------------------------------

    private static void assertFailsNaming(ClaudeStoryPicker picker, String... named) {
        assertThatThrownBy(() -> picker.ask(target(null))).isInstanceOf(IllegalStateException.class)
                .hasMessageContainingAll(named);
    }

    /** Everything a log line would show, causes included. */
    private static String stackTrace(Throwable thrown) {
        StringWriter text = new StringWriter();
        thrown.printStackTrace(new PrintWriter(text));
        return text.toString();
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private AnthropicOkHttpClient.Builder client() {
        return AnthropicOkHttpClient.builder().baseUrl(url()).apiKey("made-up-key").maxRetries(0);
    }

    private ClaudeStoryPicker picker() {
        return picker(client());
    }

    private static ClaudeStoryPicker picker(AnthropicOkHttpClient.Builder builder) {
        AnthropicClient client = builder.build();
        return new ClaudeStoryPicker("claude-haiku-5-5", () -> client);
    }

    private static StoryTarget target(String description) {
        return new StoryTarget("Q81001", "Old Mill", description, 42, "https://en.wikipedia.org/wiki/Old_Mill",
                List.of("It opened in 1900.", "A fire ate the roof."));
    }

    private JsonNode request() {
        assertThat(requests).hasSize(1);
        return MAPPER.readTree(requests.getFirst());
    }

    private static String message(String stopReason, String text) {
        return """
                {"id": "msg_1", "type": "message", "role": "assistant", "model": "claude-haiku-5-5",
                 "content": [{"type": "thinking", "thinking": "A fire is a story.", "signature": "made-up"},
                             {"type": "text", "text": %s}], "stop_reason": "%s", "stop_sequence": null,
                 "usage": {"input_tokens": 1, "output_tokens": 1}}"""
                .formatted(MAPPER.writeValueAsString(text), stopReason);
    }

    private static String refusal(String details) {
        return """
                {"id": "msg_1", "type": "message", "role": "assistant", "model": "claude-haiku-5-5",
                 "content": [], "stop_reason": "refusal", "stop_sequence": null, "stop_details": %s,
                 "usage": {"input_tokens": 1, "output_tokens": 1}}""".formatted(details);
    }

    private static String error(String type, String message) {
        return "{\"type\": \"error\", \"error\": {\"type\": \"%s\", \"message\": \"%s\"}}".formatted(type, message);
    }
}
