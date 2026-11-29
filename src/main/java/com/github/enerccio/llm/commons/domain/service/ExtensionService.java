package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.instruct.verify.ExtensionVerification;
import org.osgi.framework.Bundle;

import java.io.File;

/**
 * The hooks of the extensions into the {@code @Extendable} classes: decorators that run before and after their methods, with the arguments,
 * the local variables and the return value of the call.
 */
public interface ExtensionService {

    /** The context of one call of an instrumented method of {@code owner}; made by the woven code. */
    ExtendableMethodContext createContextHolder(Object owner);

    /**
     * Runs the decorator before and after every call of the method of the class (by name, all overloads), after the decorators registered
     * before it.
     */
    void registerDecorator(ExtensionDecorator decorator, String className, String methodName) throws Exception;
    /** Removes the decorator from every method it was registered for, in {@code onExtensionUnload}. */
    void unregisterDecorator(ExtensionDecorator decorator);

    /**
     * Checks that the extension fits this version of the application, without running it. The classes of the
     * extension are scanned (the classes of {@code jar} are read from the installed {@code bundle}); every
     * {@code registerDecorator} call is followed to the class and method it decorates, and the registered decorator is
     * checked for what it asks from its {@link ExtendableMethodContext} - arguments, local variables, fields and
     * methods - against the real classes of the application. Only the decorators themselves are scanned: when a
     * context is handed over to another class, nothing is checked there.
     * <p>
     * The report is written next to the JAR, named after it: {@code name.valid} or {@code name.invalid} (the one of
     * the opposite result is deleted).
     *
     * @return the result, {@link ExtensionVerification#valid()} is false when the extension asks for something that
     * does not exist
     */
    ExtensionVerification verifyExtension(Bundle bundle, File jar) throws Exception;

    /** Runs the decorators of the method before its body; called by the woven code. */
    void onExtendableMethodEnter(Class<?> cls, Object extendableSelf, ExtendableMethodContext context, String method);
    /** Runs the decorators of the method after its body (also when it threw); called by the woven code. */
    void onExtendableMethodLeave(Class<?> cls, Object extendableSelf, ExtendableMethodContext context, String method, Throwable throwing);

    /**
     * What a decorator sees of one call: the arguments and the named locals the method registered, its fields and methods by reflection,
     * and the return value. Asking for a name or type that is not there throws a {@code ModCompatibilityException} that says the class was
     * changed.
     */
    interface ExtendableMethodContext {

        /** Registers a local variable of the method; called by the woven code. */
        void registerLocalVariable(String name, Object value, Class<?> type);
        /** The local variable, checked against the type; throws when the method has none of that name or type. */
        <T> T getLocalVariable(String name, Class<T> type) throws Exception;
        /** Whether the method registered a local variable of that name. */
        boolean hasLocalVariable(String name);
        /** Whether the method registered a local variable of that name and type. */
        boolean hasLocalVariable(String name, Class<?> isOfType);
        /**
         * Reads a field of the object (private ones too, and those of its superclasses), checked against the type; throws when there is
         * none.
         */
        <T> T getReflectiveFieldValue(Object object, String field, Class<T> fieldReturnType);
        /** Writes a field of the object (private ones too), checked against the type; throws when there is none. */
        <T> void setReflectiveFieldValue(Object object, String field, T value, Class<T> fieldReturnType);
        /**
         * Registers an argument of the method; called by the woven code. The method reads the argument back through the returned refresher.
         */
        MethodArgumentRefresher registerMethodArgument(String name, Object value, Class<?> type);
        /** The argument of the call, checked against the type; throws when the method has none of that name or type. */
        <T> T getMethodArgument(String name, Class<T> type) throws Exception;
        /** Whether the method has an argument of that name. */
        boolean hasMethodArgument(String name);
        /** Whether the method has an argument of that name and type. */
        boolean hasMethodArgument(String name, Class<?> isOfType);
        /** Calls a method of the object (private ones too) and returns its result, checked against the type; throws when there is none. */
        <T> T callReflectiveMethod(Object object, String methodName, Class<?>[] argumentTypes, Object[] arguments, Class<T> returnType);

        /**
         * Called by the instrumented method when it returns a value, before the decorators run: {@code value} is what
         * the body returned (primitives boxed), {@code type} the declared return type ({@code int.class} for
         * {@code int}). Not called by {@code void} methods and when the method throws.
         */
        void registerReturnValue(Object value, Class<?> type);

        /**
         * Called by the instrumented method after the decorators ran: the value to return, the one the last decorator
         * left with {@link #setCurrentReturn(Object)}, the original one if none did.
         */
        Object resolveReturnValue();

        /**
         * Whether the method returned a value: false in {@code onMethodEnter}, for a {@code void} method and when the
         * method throws.
         */
        boolean hasReturn();

        /**
         * What the body of the method returned, whatever the decorators did. The type is checked against the declared
         * return type of the method like the type of an argument (primitives: {@code int.class}).
         */
        <T> T getOriginalReturn(Class<T> type);

        /**
         * What the method returns as of now: the original value, or the value set by the decorator that ran before
         * (decorators on the same method are chained in the order they were registered).
         */
        <T> T getCurrentReturn(Class<T> type);

        /**
         * Replaces the value the method returns (the decorators that follow see it as the current return value). The
         * value has to fit the declared return type, a primitive one cannot be {@code null}; otherwise the call is
         * refused and the current return value stays.
         */
        void setCurrentReturn(Object value);
    }

    /** Gives the current value of an argument of the call. */
    interface MethodArgumentRefresher {
        /** The current value of the argument. */
        Object get();
    }

    /**
     * Code of an extension that runs before and after a method of an {@code @Extendable} class, see {@link
     * ExtensionService#registerDecorator}.
     */
    interface ExtensionDecorator {

        /** Runs before the body of the method: can read and replace the arguments. */
        void onMethodEnter(Object instrumented, ExtendableMethodContext context) throws Exception;
        /**
         * Runs after the body of the method, also when it threw ({@code throwing} not null): can read the locals and replace the return
         * value.
         */
        void onMethodLeave(Object instrumented, ExtendableMethodContext context, Throwable throwing) throws Exception;

    }



}
