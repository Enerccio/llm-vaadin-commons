package com.github.enerccio.llm.commons.instruct.fixtures.good;

import com.github.enerccio.llm.commons.extensions.ExtensionService;
import com.github.enerccio.llm.commons.extensions.ExtensionService.ExtendableMethodContext;
import com.github.enerccio.llm.commons.extensions.ExtensionService.ExtensionDecorator;
import com.vaadin.flow.component.button.Button;

/** A plugin of the verifier's test whose decorators ask only for what {@code ConfirmDialog} has. */
public class GoodPlugin {

    /** Registers the decorators. */
    public void load(ExtensionService service) throws Exception {
        service.registerDecorator(new MessageDecorator(), "com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog", "getMessage");
        service.registerDecorator(new CreateDecorator(), "com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog", "create");
    }

    static class MessageDecorator implements ExtensionDecorator {
        @Override
        public void onMethodEnter(Object instrumented, ExtendableMethodContext context) throws Exception {
            context.getMethodArgument("message", String.class);
        }

        @Override
        public void onMethodLeave(Object instrumented, ExtendableMethodContext context, Throwable throwing) throws Exception {
            context.setCurrentReturn(context.getOriginalReturn(String.class) + "!");
        }
    }

    static class CreateDecorator implements ExtensionDecorator {
        @Override
        public void onMethodEnter(Object instrumented, ExtendableMethodContext context) {
        }

        @Override
        public void onMethodLeave(Object instrumented, ExtendableMethodContext context, Throwable throwing) throws Exception {
            context.getLocalVariable("yes", Button.class).setText("Sure");
        }
    }
}
