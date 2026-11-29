package com.github.enerccio.llm.commons.instruct;

import com.github.enerccio.llm.commons.extensions.ExtensionService;
import com.github.enerccio.llm.commons.extensions.ExtensionService.ExtendableMethodContext;
import com.github.enerccio.llm.commons.extensions.ExtensionService.ExtensionDecorator;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.vaadin.flow.component.Html;
import com.vaadin.flow.component.button.Button;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Decorators of {@code @Extendable} methods on a class the build wove ({@code BuildTimeWeaver}, {@link ConfirmDialog}): a
 * decorator runs before and after the method, reads its arguments and named locals, replaces the return value (chained
 * in the order of registration), and one that throws breaks neither the method nor the other decorators.
 */
class ExtendableDecoratorTest extends PlatformUITestBase {

    private static final String CLASS = ConfirmDialog.class.getName();

    @Autowired
    private ExtensionService extensionService;

    private final List<ExtensionDecorator> registered = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private int yes;

    @BeforeEach
    void setUp() throws Exception {
        login();
    }

    @AfterEach
    void unregister() {
        registered.forEach(extensionService::unregisterDecorator);
    }

    private void register(String method, ExtensionDecorator decorator) throws Exception {
        extensionService.registerDecorator(decorator, CLASS, method);
        registered.add(decorator);
    }

    /** A decorator from two lambdas. */
    private interface Enter {
        void run(Object self, ExtendableMethodContext context) throws Exception;
    }

    private interface Leave {
        void run(Object self, ExtendableMethodContext context, Throwable throwing) throws Exception;
    }

    private static ExtensionDecorator decorator(Enter enter, Leave leave) {
        return new ExtensionDecorator() {
            @Override
            public void onMethodEnter(Object instrumented, ExtendableMethodContext context) throws Exception {
                enter.run(instrumented, context);
            }

            @Override
            public void onMethodLeave(Object instrumented, ExtendableMethodContext context, Throwable throwing) throws Exception {
                leave.run(instrumented, context, throwing);
            }
        };
    }

    private String shownMessage() {
        return _get(Html.class).getInnerHtml();
    }

    @Test
    void theClassIsWoven() {
        assertThat(ConfirmDialog.class.isAnnotationPresent(com.github.enerccio.llm.commons.instruct.Woven.class)).isTrue();
    }

    @Test
    void aDecoratorRunsAroundTheMethodAndReadsItsArgument() throws Exception {
        register("getMessage", decorator(
                (self, context) -> calls.add("enter " + context.getMethodArgument("message", String.class)),
                (self, context, throwing) -> calls.add("leave " + context.getOriginalReturn(String.class))));

        ConfirmDialog.show("a & b", () -> yes++);

        assertThat(calls).containsExactly("enter a & b", "leave a &amp; b");
        assertThat(shownMessage()).isEqualTo("a &amp; b");
    }

    @Test
    void decoratorsReplaceTheReturnValueInTheOrderTheyWereRegistered() throws Exception {
        register("getMessage", decorator((self, context) -> { },
                (self, context, throwing) -> context.setCurrentReturn(context.getCurrentReturn(String.class) + " one")));
        register("getMessage", decorator((self, context) -> { },
                (self, context, throwing) -> {
                    calls.add(context.getOriginalReturn(String.class) + " | " + context.getCurrentReturn(String.class));
                    context.setCurrentReturn(context.getCurrentReturn(String.class) + " two");
                }));

        ConfirmDialog.show("start", () -> yes++);

        assertThat(calls).containsExactly("start | start one");
        assertThat(shownMessage()).isEqualTo("start one two");
    }

    @Test
    void aDecoratorReadsTheNamedLocalsAfterTheMethod() throws Exception {
        List<Button> buttons = new ArrayList<>();
        register("create", decorator((self, context) -> { },
                (self, context, throwing) -> buttons.add(context.getLocalVariable("yes", Button.class))));

        ConfirmDialog.show("question", () -> yes++);

        assertThat(buttons).hasSize(1);
        _click(buttons.getFirst());
        assertThat(yes).isEqualTo(1);
    }

    @Test
    void aDecoratorThatThrowsBreaksNeitherTheMethodNorTheOthers() throws Exception {
        register("getMessage", decorator((self, context) -> {
            throw new IllegalStateException("enter fails");
        }, (self, context, throwing) -> {
            throw new IllegalStateException("leave fails");
        }));
        register("getMessage", decorator((self, context) -> calls.add("second enter"),
                (self, context, throwing) -> calls.add("second leave")));

        ConfirmDialog.show("still shown", () -> yes++);

        assertThat(calls).containsExactly("second enter", "second leave");
        assertThat(shownMessage()).isEqualTo("still shown");
    }

    @Test
    void anUnregisteredDecoratorNoLongerRuns() throws Exception {
        ExtensionDecorator decorator = decorator((self, context) -> calls.add("enter"), (self, context, throwing) -> calls.add("leave"));
        register("getMessage", decorator);
        extensionService.unregisterDecorator(decorator);

        ConfirmDialog.show("plain", () -> yes++);

        assertThat(calls).isEmpty();
    }
}
