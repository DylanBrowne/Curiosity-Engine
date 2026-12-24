package com.curiosityengine.pipeline.story;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicRetryableException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.UnexpectedStatusCodeException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RefusalStopDetails;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks a Claude model through Anthropic's Messages API (ADR 0007). It exists only while {@value #MODEL_PROPERTY} is
 * set, because a run costs money.
 *
 * <p>The request is the one that was compared: the instructions, the form of the question, the answer format, the
 * effort and the token limit. A change to any of them means a new {@link #PROMPT_VERSION} and a new check of the picks.
 *
 * <p>The client is made at the first question, so that no other command reads or needs a credential. The SDK takes it
 * from {@code ANTHROPIC_API_KEY}, {@code ANTHROPIC_AUTH_TOKEN} or an {@code ant auth login} profile. It also keeps its
 * own retries, and {@link PickStoriesJob} tries again on top of those.
 */
@Component
@Conditional(ClaudeStoryPicker.ModelIsSet.class)
class ClaudeStoryPicker implements StoryPicker {

    static final String MODEL_PROPERTY = "curiosity.stories.model";
    private static final int PROMPT_VERSION = 1;
    private static final long MAX_TOKENS = 2000;
    private static final Duration TIMEOUT = Duration.ofSeconds(60);
    private static final String CREDENTIAL_FIX = "run 'ant auth login' or set ANTHROPIC_API_KEY";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final String model;
    private final Supplier<AnthropicClient> clientFactory;
    private final String instructions = instructions();
    private AnthropicClient client;

    @Autowired
    ClaudeStoryPicker(@Value("${" + MODEL_PROPERTY + "}") String model) {
        this(model, () -> AnthropicOkHttpClient.builder().fromEnv().timeout(TIMEOUT).build());
    }

    ClaudeStoryPicker(String model, Supplier<AnthropicClient> clientFactory) {
        this.model = model;
        this.clientFactory = clientFactory;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public int promptVersion() {
        return PROMPT_VERSION;
    }

    /**
     * @return the text of the reply. A refusal is a reply too: it comes back as {@code {"refusal":"<category>"}}, so
     *         that it is stored and the place is not asked again.
     * @throws IllegalStateException if no place could be answered, for example without a credential
     */
    @Override
    public String ask(StoryTarget target) throws NoAnswerException {
        MessageCreateParams request = request(target);
        AnthropicClient connected = client();
        try {
            return reply(connected.messages().create(request));
        } catch (AnthropicIoException | AnthropicRetryableException | AnthropicInvalidDataException e) {
            throw new NoAnswerException("no readable reply from the Claude API: " + e.getMessage(), e);
        } catch (AnthropicServiceException e) {
            int status = e.statusCode();
            if (status == 408 || status == 409 || status == 429 || status >= 500) {
                throw new NoAnswerException("the Claude API answered " + status + ": " + e.getMessage(), e);
            }
            throw cannotWork(e);
        // What is left is about the credential. The SDK throws IllegalArgumentException for one with a line break or a
        // non-ASCII character; its message names the header and the position, not the value.
        } catch (AnthropicException | IllegalArgumentException e) {
            throw new IllegalStateException("could not sign in to the Claude API; " + CREDENTIAL_FIX + ": "
                    + e.getMessage(), e);
        }
    }

    /** A status that every place would get, so the run stops at once and says what to change. */
    static IllegalStateException cannotWork(AnthropicServiceException e) {
        int status = e.statusCode();
        String apiMessage = e.apiMessage().orElse(e.getMessage());
        String fix;
        // The sign-in endpoint refuses an expired profile with a 400, which the SDK reports as "unexpected".
        if (status == 401 || status == 403 || (status == 400 && e instanceof UnexpectedStatusCodeException)) {
            fix = "the Claude API refused the credential; " + CREDENTIAL_FIX;
        } else if (status == 404) {
            fix = "the Claude API does not know the model; check " + MODEL_PROPERTY;
        } else if (status == 402 || (status == 400 && apiMessage.contains("credit balance is too low"))) {
            fix = "the account has no credit; see billing in the Claude Console";
        } else {
            fix = "the Claude API refused the request";
        }
        return new IllegalStateException("%s (status %d: %s)".formatted(fix, status, apiMessage), e);
    }

    private AnthropicClient client() {
        if (client == null) {
            try {
                client = clientFactory.get();
            } catch (RuntimeException e) {
                throw new IllegalStateException("could not set up the Claude client; " + CREDENTIAL_FIX + ": "
                        + e.getMessage(), e);
            }
        }
        return client;
    }

    private MessageCreateParams request(StoryTarget target) {
        return MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                .system(instructions)
                .addUserMessage(question(target))
                .outputConfig(OutputConfig.builder()
                        .effort(OutputConfig.Effort.MEDIUM)
                        .format(JsonOutputFormat.builder().schema(answerSchema()).build())
                        .build())
                .build();
    }

    private static String question(StoryTarget target) {
        StringBuilder question = new StringBuilder("Name: ").append(target.label())
                .append("\nDescription: ")
                .append(target.description() == null || target.description().isEmpty()
                        ? "none" : target.description())
                .append("\nSentences:");
        List<String> sentences = target.sentences();
        for (int i = 0; i < sentences.size(); i++) {
            question.append('\n').append(i + 1).append(". ").append(sentences.get(i));
        }
        return question.toString();
    }

    /** The model fills the fields in this order, so the maps must keep it. */
    private static JsonOutputFormat.Schema answerSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("why", Map.of("type", "string"));
        properties.put("destination", Map.of("type", "boolean"));
        properties.put("sentence", Map.of("type", List.of("integer", "null")));
        return JsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(properties))
                .putAdditionalProperty("required", JsonValue.from(List.of("why", "destination", "sentence")))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build();
    }

    private static String reply(Message message) {
        if (message.stopReason().filter(StopReason.REFUSAL::equals).isPresent()) {
            String category = message.stopDetails()
                    .flatMap(RefusalStopDetails::category)
                    .map(RefusalStopDetails.Category::asString)
                    .orElse("unknown");
            return MAPPER.writeValueAsString(Map.of("refusal", category));
        }
        return message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(TextBlock::text)
                .collect(Collectors.joining());
    }

    private static String instructions() {
        try {
            return new ClassPathResource("story/prompt-v" + PROMPT_VERSION + ".txt")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("The story picker's instructions cannot be read", e);
        }
    }

    /** Set and not blank: an empty value, as an unset variable leaves behind, does not turn the picker on. */
    static class ModelIsSet implements Condition {

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return !context.getEnvironment().getProperty(MODEL_PROPERTY, "").isBlank();
        }
    }
}
