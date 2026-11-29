package com.github.enerccio.llm.commons.domain.templates;

import com.github.enerccio.llm.commons.utils.AppClock;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.function.IntFunction;

/**
 * Environment that macros are evaluated against (who the characters are, which model is used, what the conversation looks
 * like so far, variables...).
 * <p>
 * One instance is created per generation and shared by every template processed during that generation (user prompt,
 * all included pieces, master template), so a variable set in one piece is visible in the following ones
 * and in the master template.
 */
public class TemplateContext {

    private String povCharacter;
    private String presentCharacters;
    private String sceneSetting;
    private String instructions;
    private String narrativePov;
    private String narrativeTense;
    private String style;
    private String manuscriptName;
    private String manuscriptDescription;

    private String modelName;
    private Integer maxContextTokens;
    private Integer maxResponseTokens;
    /**
     * SillyTavern-like generation type: normal, regenerate, swipe or quiet.
     */
    private String generationType = "normal";

    /**
     * Responses of the current branch, oldest first, not including the message being generated.
     */
    private List<String> storyMessages = new ArrayList<>();
    private String lastInstructions;
    private Date lastMessageTime;
    private String latestSummary;
    /**
     * The n-th closest summary of the branch (1 is the closest, the one of {@link #latestSummary}), empty when there is
     * none; looked up when a template asks, a long branch has many. {@code null} when the render has no branch.
     */
    private IntFunction<String> summaryLookup;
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
    public TemplateContext fork() {
        TemplateContext copy = new TemplateContext();
        copy.povCharacter = povCharacter;
        copy.presentCharacters = presentCharacters;
        copy.sceneSetting = sceneSetting;
        copy.instructions = instructions;
        copy.narrativePov = narrativePov;
        copy.narrativeTense = narrativeTense;
        copy.style = style;
        copy.manuscriptName = manuscriptName;
        copy.manuscriptDescription = manuscriptDescription;
        copy.modelName = modelName;
        copy.maxContextTokens = maxContextTokens;
        copy.maxResponseTokens = maxResponseTokens;
        copy.generationType = generationType;
        copy.storyMessages = new ArrayList<>(storyMessages);
        copy.lastInstructions = lastInstructions;
        copy.lastMessageTime = lastMessageTime;
        copy.latestSummary = latestSummary;
        copy.summaryLookup = summaryLookup;
        copy.currentMessage = currentMessage;
        copy.pickSeed = pickSeed;
        copy.variables = variables.copy();
        copy.clock = clock;
        copy.random = random;
        // shared on purpose: the answers it keeps are the same for the estimation render and the real one
        copy.commandRunner = commandRunner;
        return copy;
    }

    /**
     * Value of a context property by name, used as a fallback when a template references a variable that its
     * {@link TemplateData} does not define (so {{povCharacter}} works in every template).
     *
     * @return {@code null} if there is no such property
     */
    public PropertyValue property(String name) {
        if (name == null) {
            return null;
        }
        return switch (name) {
            case "povCharacter" -> new PropertyValue(povCharacter);
            case "presentCharacters" -> new PropertyValue(presentCharacters);
            case "sceneSetting" -> new PropertyValue(sceneSetting);
            case "instructions" -> new PropertyValue(instructions);
            case "narrativePov" -> new PropertyValue(narrativePov);
            case "narrativeTense" -> new PropertyValue(narrativeTense);
            case "style" -> new PropertyValue(style);
            case "manuscriptName" -> new PropertyValue(manuscriptName);
            case "manuscriptDescription" -> new PropertyValue(manuscriptDescription);
            default -> null;
        };
    }

    /** The value of a property of the context, which can be {@code null}. */
    public record PropertyValue(Object value) {
    }

    /** The name of the point of view character ({{char}}, {{user}}). */
    public String getPovCharacter() {
        return povCharacter;
    }

    /** Sets the name of the point of view character ({{char}}, {{user}}). */
    public void setPovCharacter(String povCharacter) {
        this.povCharacter = povCharacter;
    }

    /** The characters present in the scene, separated by commas or lines ({{group}}). */
    public String getPresentCharacters() {
        return presentCharacters;
    }

    /** Sets the characters present in the scene, separated by commas or lines ({{group}}). */
    public void setPresentCharacters(String presentCharacters) {
        this.presentCharacters = presentCharacters;
    }

    /** The setting of the scene ({{scenario}}). */
    public String getSceneSetting() {
        return sceneSetting;
    }

    /** Sets the setting of the scene ({{scenario}}). */
    public void setSceneSetting(String sceneSetting) {
        this.sceneSetting = sceneSetting;
    }

    /** The instructions written for the current turn ({{input}}). */
    public String getInstructions() {
        return instructions;
    }

    /** Sets the instructions written for the current turn ({{input}}). */
    public void setInstructions(String instructions) {
        this.instructions = instructions;
    }

    /** The narrative point of view. */
    public String getNarrativePov() {
        return narrativePov;
    }

    /** Sets the narrative point of view. */
    public void setNarrativePov(String narrativePov) {
        this.narrativePov = narrativePov;
    }

    /** The narrative tense. */
    public String getNarrativeTense() {
        return narrativeTense;
    }

    /** Sets the narrative tense. */
    public void setNarrativeTense(String narrativeTense) {
        this.narrativeTense = narrativeTense;
    }

    /** The writing style. */
    public String getStyle() {
        return style;
    }

    /** Sets the writing style. */
    public void setStyle(String style) {
        this.style = style;
    }

    /** The name of the work being written. */
    public String getManuscriptName() {
        return manuscriptName;
    }

    /** Sets the name of the work being written. */
    public void setManuscriptName(String manuscriptName) {
        this.manuscriptName = manuscriptName;
    }

    /** The description of the work being written ({{description}}). */
    public String getManuscriptDescription() {
        return manuscriptDescription;
    }

    /** Sets the description of the work being written ({{description}}). */
    public void setManuscriptDescription(String manuscriptDescription) {
        this.manuscriptDescription = manuscriptDescription;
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

    /** The responses of the current branch, oldest first, not including the message being generated. */
    public List<String> getStoryMessages() {
        return storyMessages;
    }

    /** Sets the responses of the current branch, oldest first, not including the message being generated. */
    public void setStoryMessages(List<String> storyMessages) {
        this.storyMessages = storyMessages == null ? new ArrayList<>() : storyMessages;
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

    /** The closest summary of the branch ({{summary}}). */
    public String getLatestSummary() {
        return latestSummary;
    }

    /** Sets the closest summary of the branch ({{summary}}). */
    public void setLatestSummary(String latestSummary) {
        this.latestSummary = latestSummary;
    }

    /** The lookup of the n-th closest summary of the branch (1 is the closest), {@code null} when the render has no branch. */
    public IntFunction<String> getSummaryLookup() {
        return summaryLookup;
    }

    /** Sets the lookup of the n-th closest summary of the branch (1 is the closest), {@code null} when the render has no branch. */
    public void setSummaryLookup(IntFunction<String> summaryLookup) {
        this.summaryLookup = summaryLookup;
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
