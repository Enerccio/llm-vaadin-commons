package com.github.enerccio.llm.commons.domain.templates;

import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.github.enerccio.llm.commons.utils.AppClock;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Environment that macros are evaluated against (which model is used, what the conversation looks like so far, the
 * instructions of the turn, variables...). An application subclasses it for what its templates know of its objects (its own
 * properties in {@link #property} and {@link #describedProperties}, its fields in {@link #copyTo}).
 * <p>
 * One instance is created per generation and shared by every template processed during that generation (user prompt,
 * all included pieces, master template), so a variable set in one piece is visible in the following ones
 * and in the master template.
 */
public class TemplateContext {

    private String instructions;

    private String modelName;
    private Integer maxContextTokens;
    private Integer maxResponseTokens;
    /**
     * SillyTavern-like generation type: normal, regenerate, swipe or quiet.
     */
    private String generationType = "normal";

    /**
     * The messages so far, oldest first, not including the message being generated.
     */
    private List<String> messages = new ArrayList<>();
    private String lastInstructions;
    private Date lastMessageTime;
    /**
     * Text of the message a regenerate or a swipe replaces, {@code null} for a new one.
     */
    private String currentMessage;

    /**
     * Seed used for stable {{pick}} results - usually the id of the object the template renders for.
     */
    private String pickSeed = "";

    private TemplateVariables variables = new TemplateVariables();
    private Clock clock = AppClock.INSTANCE;
    private Random random = new Random();

    /**
     * Runs {{command::name}}, {@code null} when the render has no scope to run commands in.
     */
    private CommandMacroRunner commandRunner;

    /**
     * Copy of this context with copied variables - use it for "dry" renders (token estimation) whose side effects
     * must not leak into the real render.
     */
    public final TemplateContext fork() {
        TemplateContext copy = newInstance();
        copyTo(copy);
        return copy;
    }

    /** A new empty context of the class, for {@link #fork()}; a subclass returns one of its own. */
    protected TemplateContext newInstance() {
        return new TemplateContext();
    }

    /** Copies the state into the copy {@link #fork()} made; a subclass copies its fields too and calls this. */
    protected void copyTo(TemplateContext copy) {
        copy.instructions = instructions;
        copy.modelName = modelName;
        copy.maxContextTokens = maxContextTokens;
        copy.maxResponseTokens = maxResponseTokens;
        copy.generationType = generationType;
        copy.messages = new ArrayList<>(messages);
        copy.lastInstructions = lastInstructions;
        copy.lastMessageTime = lastMessageTime;
        copy.currentMessage = currentMessage;
        copy.pickSeed = pickSeed;
        copy.variables = variables.copy();
        copy.clock = clock;
        copy.random = random;
        // shared on purpose: the answers it keeps are the same for the estimation render and the real one
        copy.commandRunner = commandRunner;
    }

    /**
     * Value of a context property by name, used as a fallback when a template references a variable that its
     * {@link TemplateData} does not define (so {{instructions}} works in every template; an application adds its own).
     *
     * @return {@code null} if there is no such property
     */
    public PropertyValue property(String name) {
        if (name == null) {
            return null;
        }
        return switch (name) {
            case "instructions" -> new PropertyValue(instructions);
            default -> null;
        };
    }

    /**
     * The properties {@link #property} knows with their descriptions, for the hints of a template field (in the order shown).
     * A subclass adds its own to the map of {@code super}.
     */
    public Map<String, LocalizationKey> describedProperties() {
        Map<String, LocalizationKey> properties = new LinkedHashMap<>();
        properties.put("instructions", L.DESC_TEMPLATE_INSTRUCTIONS);
        return properties;
    }

    /**
     * More properties for the hints of a template field, after {@link #describedProperties()}: name and a description that
     * is already in the language of the user. For names an application takes from its extensions at run time, whose
     * texts are not keys of a bundle. Empty here.
     */
    public Map<String, String> extraPropertyHints() {
        return new LinkedHashMap<>();
    }

    /** The value of a property of the context, which can be {@code null}. */
    public record PropertyValue(Object value) {
    }

    /** The instructions written for the current turn ({{input}}). */
    public String getInstructions() {
        return instructions;
    }

    /** Sets the instructions written for the current turn ({{input}}). */
    public void setInstructions(String instructions) {
        this.instructions = instructions;
    }

    /** The name of the model that generates ({{model}}). */
    public String getModelName() {
        return modelName;
    }

    /** Sets the name of the model that generates ({{model}}). */
    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    /** The context size of the model in tokens, {@code null} when not known. */
    public Integer getMaxContextTokens() {
        return maxContextTokens;
    }

    /** Sets the context size of the model in tokens, {@code null} when not known. */
    public void setMaxContextTokens(Integer maxContextTokens) {
        this.maxContextTokens = maxContextTokens;
    }

    /** The maximal length of the response in tokens, {@code null} when not known. */
    public Integer getMaxResponseTokens() {
        return maxResponseTokens;
    }

    /** Sets the maximal length of the response in tokens, {@code null} when not known. */
    public void setMaxResponseTokens(Integer maxResponseTokens) {
        this.maxResponseTokens = maxResponseTokens;
    }

    /** The sillyTavern-like generation type: normal, regenerate, swipe or quiet. */
    public String getGenerationType() {
        return generationType;
    }

    /** Sets the sillyTavern-like generation type: normal, regenerate, swipe or quiet. */
    public void setGenerationType(String generationType) {
        this.generationType = generationType;
    }

    /** The messages so far, oldest first, not including the message being generated. */
    public List<String> getMessages() {
        return messages;
    }

    /** Sets the messages so far, oldest first, not including the message being generated. */
    public void setMessages(List<String> messages) {
        this.messages = messages == null ? new ArrayList<>() : messages;
    }

    /** The instructions used for the last message ({{lastUserMessage}}). */
    public String getLastInstructions() {
        return lastInstructions;
    }

    /** Sets the instructions used for the last message ({{lastUserMessage}}). */
    public void setLastInstructions(String lastInstructions) {
        this.lastInstructions = lastInstructions;
    }

    /** The time of the last message. */
    public Date getLastMessageTime() {
        return lastMessageTime;
    }

    /** Sets the time of the last message. */
    public void setLastMessageTime(Date lastMessageTime) {
        this.lastMessageTime = lastMessageTime;
    }

    /** The text of the message a regenerate or a swipe replaces, {@code null} for a new one. */
    public String getCurrentMessage() {
        return currentMessage;
    }

    /** Sets the text of the message a regenerate or a swipe replaces, {@code null} for a new one. */
    public void setCurrentMessage(String currentMessage) {
        this.currentMessage = currentMessage;
    }

    /** The seed used for stable {{pick}} results, usually the id of the object the template renders for. */
    public String getPickSeed() {
        return pickSeed;
    }

    /** Sets the seed used for stable {{pick}} results, usually the id of the object the template renders for. */
    public void setPickSeed(String pickSeed) {
        this.pickSeed = pickSeed == null ? "" : pickSeed;
    }

    /** The template variables shared by the templates of the generation. */
    public TemplateVariables getVariables() {
        return variables;
    }

    /** Sets the template variables shared by the templates of the generation. */
    public void setVariables(TemplateVariables variables) {
        this.variables = variables == null ? new TemplateVariables() : variables;
    }

    /** The clock the time and date macros read. */
    public Clock getClock() {
        return clock;
    }

    /** Sets the clock the time and date macros read. */
    public void setClock(Clock clock) {
        this.clock = clock;
    }

    /** The runner of the command macros, {@code null} when commands cannot run. */
    public CommandMacroRunner getCommandRunner() {
        return commandRunner;
    }

    /** Sets the runner of the command macros, {@code null} when commands cannot run. */
    public void setCommandRunner(CommandMacroRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    /** The source of random numbers of the random macros. */
    public Random getRandom() {
        return random;
    }

    /** Sets the source of random numbers of the random macros. */
    public void setRandom(Random random) {
        this.random = random;
    }
}
