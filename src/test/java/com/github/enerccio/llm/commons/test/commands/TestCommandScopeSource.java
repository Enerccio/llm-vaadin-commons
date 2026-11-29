package com.github.enerccio.llm.commons.test.commands;

import com.github.enerccio.llm.commons.domain.service.command.BaseCommandScope;
import com.github.enerccio.llm.commons.domain.service.command.CommandContext;
import com.github.enerccio.llm.commons.domain.service.command.CommandScopeSource;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The scope source of the platform's tests (an application has its own): a user at the command bar who answers every
 * question with {@link #answer}, and records the questions.
 */
public class TestCommandScopeSource implements CommandScopeSource {

    /** The answer to {@code confirm}. */
    public volatile boolean answer = true;

    /** The questions asked. */
    public final List<String> questions = new CopyOnWriteArrayList<>();

    @Override
    public BaseCommandScope session() {
        return new BaseCommandScope() {
            @Override
            public boolean isAgent() {
                return false;
            }

            @Override
            public boolean confirm(CommandContext context, String question) {
                questions.add(question);
                return answer && !context.isTerminated();
            }
        };
    }
}
