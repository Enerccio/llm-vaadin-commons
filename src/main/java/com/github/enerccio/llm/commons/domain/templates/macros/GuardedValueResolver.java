package com.github.enerccio.llm.commons.domain.templates.macros;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.jknack.handlebars.ValueResolver;
import com.github.jknack.handlebars.context.JavaBeanValueResolver;
import com.github.jknack.handlebars.context.MapValueResolver;
import com.github.jknack.handlebars.context.MethodValueResolver;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The resolvers a template reaches nested values with (the properties of the objects it is given: {@code {{character.name}}}),
 * kept away from what a template must never read or call. A template may come from somewhere else (an imported preset, a card), and
 * what it renders goes to a model.
 * <ul>
 *     <li>maps and the getters of beans ({@code getX}, {@code isX}), as Handlebars does by default;</li>
 *     <li>other methods without arguments only on the JDK's own types ({@code {{list.size}}}, {@code {{text.length}}}): on an entity or a
 *     service such a method may change something;</li>
 *     <li>never into, or out to, a user (the password hash, the logins), an AI (its key and headers), the configuration, anything of the
 *     security, the framework (Spring, OSGi, Vaadin, the servlet API) or reflection ({@code getClass}): such a value resolves to nothing.</li>
 * </ul>
 */
final class GuardedValueResolver implements ValueResolver {

    /** The resolvers of {@link MacroHelpers#createContext}, after its own of the template data. */
    static final List<ValueResolver> RESOLVERS = List.of(
            new GuardedValueResolver(MapValueResolver.INSTANCE, false),
            new GuardedValueResolver(JavaBeanValueResolver.INSTANCE, false),
            new GuardedValueResolver(MethodValueResolver.INSTANCE, true));

    private static final List<String> REFUSED_PACKAGES = List.of(
            "java.lang.reflect.", "java.lang.invoke.", "java.io.", "java.nio.", "java.net.",
            "org.springframework.", "org.osgi.", "org.apache.felix.", "com.vaadin.", "jakarta.", "javax.",
            "com.github.enerccio.llm.commons.domain.security.");

    private final ValueResolver resolver;
    private final boolean jdkOnly;

    private GuardedValueResolver(ValueResolver resolver, boolean jdkOnly) {
        this.resolver = resolver;
        this.jdkOnly = jdkOnly;
    }

    /** Whether a template may read the value or look into it. */
    static boolean refused(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof User || value instanceof AI || value instanceof Configuration || value instanceof Class<?>
                || value instanceof ClassLoader || value instanceof Thread || value instanceof Module) {
            return true;
        }
        String name = value.getClass().getName();
        for (String refused : REFUSED_PACKAGES) {
            if (name.startsWith(refused)) {
                return true;
            }
        }
        return false;
    }

    private boolean mayLookInto(Object context) {
        if (context == null || refused(context)) {
            return false;
        }
        return !jdkOnly || context.getClass().getName().startsWith("java.");
    }

    @Override
    public Object resolve(Object context, String name) {
        if (!mayLookInto(context)) {
            return UNRESOLVED;
        }
        Object value = resolver.resolve(context, name);
        return value != UNRESOLVED && refused(value) ? UNRESOLVED : value;
    }

    @Override
    public Object resolve(Object context) {
        if (!mayLookInto(context)) {
            return UNRESOLVED;
        }
        Object value = resolver.resolve(context);
        return value != UNRESOLVED && refused(value) ? UNRESOLVED : value;
    }

    @Override
    public Set<Map.Entry<String, Object>> propertySet(Object context) {
        if (!mayLookInto(context)) {
            return Set.of();
        }
        return resolver.propertySet(context).stream()
                .filter(entry -> !refused(entry.getValue()))
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }
}
