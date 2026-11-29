package com.github.enerccio.llm.commons.instruct.fixtures.bad;

import com.github.enerccio.llm.commons.extensions.ExtensionService;
import com.github.enerccio.llm.commons.extensions.ExtensionService.ExtendableMethodContext;
import com.github.enerccio.llm.commons.extensions.ExtensionService.ExtensionDecorator;

/** A plugin of the verifier's test whose decorators ask for things {@code ConfirmDialog} does not have. */
public class BadPlugin {

    /** Registers the decorators. */
    public void load(ExtensionService service) throws Exception {
        service.registerDecorator(new Wrong(), "com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog", "noSuchMethod");
        service.registerDecorator(new Wrong(), "com.github.enerccio.llm.commons.ui.dialogs.NoSuchDialog", "create");
        service.registerDecorator(new Wrong(), "com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog", "getMessage");
        service.registerDecorator(new WrongLocal(), "com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog", "create");
    }

    static class Wrong implements ExtensionDecorator {
        @Override
        public void onMethodEnter(Object instrumented, ExtendableMethodContext context) throws Exception {
            context.getMethodArgument("nope", String.class);
            context.getCurrentReturn(String.class);
        }

        @Override
        public void onMethodLeave(Object instrumented, ExtendableMethodContext context, Throwable throwing) throws Exception {
            context.getOriginalReturn(Integer.class);
        }
    }

    static class WrongLocal implements ExtensionDecorator {
        @Override
        public void onMethodEnter(Object instrumented, ExtendableMethodContext context) {
        }

        @Override
        public void onMethodLeave(Object instrumented, ExtendableMethodContext context, Throwable throwing) throws Exception {
            context.getLocalVariable("yes", Integer.class);
            context.getLocalVariable("missing", Object.class);
        }
    }
}
