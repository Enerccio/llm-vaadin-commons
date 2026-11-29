package com.github.enerccio.llm.commons.domain.traits;

import java.lang.annotation.*;

/**
 * Marks a method of a command suite as a command that can be run through
 * {@link com.github.enerccio.llm.commons.domain.service.CommandService}. A suite is any object whose class has such
 * methods; registering the object registers all of them. Methods that share a {@link #commandName()} are overloads of
 * one command, told apart by their {@link #signature()}. A command method is public, returns {@code void} and takes a
 * {@link com.github.enerccio.llm.commons.domain.service.command.CommandContext} as its only parameter. It reads its
 * arguments with {@code CommandContext.get(...)} and answers with {@code CommandContext.setReturn(...)}.
 * <pre>
 * public class DiceCommands {
 *     &#64;Command(commandName = "roll", humanNameText = "Roll a die", descriptionText = "Rolls a die with the given sides",
 *             dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
 *     public void roll(CommandContext context) {
 *         int sides = context.get("sides", Integer.class);
 *         context.setReturn(ThreadLocalRandom.current().nextInt(sides) + 1);
 *     }
 *
 *     &#64;Command(commandName = "coin", humanNameText = "Flip a coin", dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE)
 *     public void coin(CommandContext context) {
 *         context.setReturn(ThreadLocalRandom.current().nextBoolean() ? "heads" : "tails");
 *     }
 * }
 * </pre>
 * The suite is shared by all users and runs in parallel, so it must be stateless: keep no fields with the state of a run
 * or a user, read the current state when the command runs from the services and from the session scoped
 * {@link com.github.enerccio.llm.commons.bound.SessionPoint} (which also gives the user's
 * {@link com.github.enerccio.llm.commons.bound.SessionPoint#getWorkspace() workspace}). Anything a command needs is in
 * the {@code CommandContext} arguments.
 * The texts the user (or an agent) reads come in pairs: a localization key (shown in the language of the user) in the
 * method's {@link CommandTextSource} annotation, one per layer since an annotation holds one enum
 * ({@link CommandTexts} for the platform's {@code L}, {@code MarginaliaCommandTexts} for the application's
 * {@code M_L}), and a {@code ...Text} element here with a plain string for extensions that bring no translations. Both
 * are arrays only so that "not given" can be told from "given" (the default is the empty array); give one element, or
 * write the value alone, as for any annotation array: {@code humanName = L.LABEL_X} or
 * {@code humanNameText = "X"}. Giving both of a pair, or more than one element, is an error when the suite is
 * registered, and so is giving neither for the human name. The other texts are optional.
 * Every command declares its {@link #dataSeverity()}: whether it changes or removes the data that exists.
 * A command with {@link #async()} {@code false} must call {@code setReturn} before the method returns (otherwise it
 * returned {@code null}); an asynchronous one runs on a worker thread and may answer later, from any thread.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Command {

    /** Unique name the command is run by. The overloads of a command share it. Letters, digits, '_', '-' and '.' only. */
    String commandName();

    /**
     * Name shown to the user, as a plain text; the same for all the overloads of a command. This or the
     * {@code humanName} of the method's {@link CommandTextSource} annotation is required.
     */
    String[] humanNameText() default {};

    /** What the command does, shown to the user, as a plain text; may be left out. */
    String[] descriptionText() default {};

    /**
     * What the command does and when to use it, for an agent (LLM) that decides on this text, as a plain text; may be
     * left out.
     */
    String[] llmDescriptionText() default {};

    /**
     * The arguments this method takes, see {@link CommandParameterSignature}. Without a declaration the method takes
     * any arguments.
     */
    CommandParameterSignature signature() default @CommandParameterSignature(any = true);

    /**
     * What the command returns: the name and the type of the value. {@code void.class} (the default) when it returns
     * nothing.
     */
    CommandReturn returns() default @CommandReturn(name = "", type = void.class);

    /**
     * false: the command is run on the thread of the caller and has answered when its method returns, so it must call
     * {@code setReturn} before that. true: the command is run on a worker thread and answers whenever it calls
     * {@code setReturn} (or {@code fail}), from any thread; it may hand the work to something else.
     */
    boolean async() default false;

    /**
     * What the command does to the data that exists, see {@link CommandDataSeverity}. The user sees it in the command
     * bar, and an agent (LLM) that runs commands on its own is meant to ask the user before it runs a destructive one.
     * It defaults to {@link CommandDataSeverity#DESTRUCTIVE}, the safe assumption for a command that does not say, so
     * a command that only reads or adds data declares {@link CommandDataSeverity#NON_DESTRUCTIVE}.
     */
    CommandDataSeverity dataSeverity() default CommandDataSeverity.DESTRUCTIVE;

    /**
     * Whether an agent (LLM) can be given the command. {@code false} for a command that only makes sense for the user
     * at the book window, such as one that acts on the book the user has open: it is not offered in the allowlist of an
     * agent and an agent never gets it as a function, even when an older allowlist names it. The user can still run it
     * from the command bar. The same for all the overloads of a command.
     */
    boolean availableForAgent() default true;

    /**
     * Whether the command only reads: it changes nothing of the book, the lorebooks or the data of extensions (and
     * nothing else the user keeps), however often it is run. The runner of an agent takes a checkpoint of the working copy
     * before a round that changes something, so a command that is not declared read only is taken to change data. The same
     * for all the overloads of a command.
     */
    boolean readOnly() default false;

    /**
     * Whether a template can run the command with the {@code {{command::name::argument}}} macro and put what it returns
     * into the prompt. It is for a command that only reads and answers quickly with text, so it requires
     * {@link #readOnly()}: a template (a lorebook entry from the internet, for one) must never be able to change data.
     * The answer is kept with the part the generation continues from, so the command is not run again for every
     * template and every generation from there until the part is regenerated or swiped. The same for all the overloads of
     * a command. {@code false} by default.
     */
    boolean availableInMacros() default false;

    /**
     * How the command is used among the calls of one answer of an agent: with others ({@link BatchPolicy#BATCHABLE}, the default) or
     * alone ({@link BatchPolicy#SINGLE}), for a command that makes a call to a model, for example. A policy is advice about use,
     * and an agent can be set to ignore it. Declare it on every overload of the command (the runner takes the command as single when
     * any of them is).
     */
    BatchPolicy batch() default BatchPolicy.BATCHABLE;

    /**
     * Several can be given, as an array or as one text with the names separated by commas.
     * Names of the commands that only make sense together with this one, such as a command that lists what another one
     * accepts. An agent gets the command only with all of them: allowing it allows them too (an agent that was set up before
     * the link existed gets them as well, the allowlist is completed whenever it is read), and a command whose linked command
     * is not registered or not {@link #availableForAgent() available for an agent} is not offered at all. Declare the link on both
     * sides to have the commands always together. The same for all the overloads of a command. None by default.
     */
    String[] linkedCommand() default {};

    /**
     * Whether the command shows its progress in the story itself: it generates a part, which streams into the story tab that the command
     * bar belongs to ({@link com.github.enerccio.marginalia.domain.service.command.CommandScope#getGenerationView()}), and the round
     * button of the story stops it. The command bar then opens no progress window for it. Only for an {@link #async()} command; the
     * same for all the overloads of a command. {@code false} by default.
     */
    boolean progressInStory() default false;

}
