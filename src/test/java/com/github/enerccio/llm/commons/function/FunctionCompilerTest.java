package com.github.enerccio.llm.commons.function;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.enerccio.llm.commons.domain.service.function.FunctionCompiler;
import com.github.enerccio.llm.commons.domain.service.function.FunctionContinuation;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.traits.LLMFunction;
import com.github.enerccio.llm.commons.domain.traits.LLMParam;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link FunctionCompiler} directly, for what {@code FunctionRegistryTest} does not reach through the registry: the functions
 * come sorted, a parameter renamed by {@code @LLMParam}, a JSON parameter takes any JSON, and the methods that are refused; a
 * recursive type is one of them (the schemas are inlined).
 */
class FunctionCompilerTest {

    /** A tree: its schema refers to itself. */
    public record Node(String label, List<Node> children) {
    }

    interface Tools {
        @LLMFunction(description = "Second by name")
        void zeta(FunctionContinuation<Void> done, @LLMParam(name = "the_text", description = "Some text", required = false) String text);

        @LLMFunction
        void alpha(FunctionContinuation<Void> done, JsonNode anything);

    }

    interface Recursive {
        @LLMFunction
        void tree(FunctionContinuation<Void> done, Node root);
    }

    @Test
    void theFunctionsOfAnInterface() {
        List<FunctionDefinition> definitions = FunctionCompiler.compile(Tools.class);

        assertThat(definitions).extracting(FunctionDefinition::getName).containsExactly("alpha", "zeta");
        FunctionDefinition zeta = definitions.get(1);
        assertThat(zeta.getDescription()).isEqualTo("Second by name");
        assertThat(zeta.getParametersSchema().at("/properties/the_text/description").asText()).isEqualTo("Some text");
        assertThat(zeta.getParametersSchema().has("required")).as("an optional parameter").isFalse();
        assertThat(zeta.getParametersSchema().get("additionalProperties").asBoolean()).isFalse();

        assertThat(definitions.get(0).getParametersSchema().at("/properties/anything").isEmpty()).as("any JSON").isTrue();
    }

    interface DuplicateParameter {
        @LLMFunction
        void f(FunctionContinuation<Void> done, @LLMParam(name = "x") String a, @LLMParam(name = "x") String b);
    }

    interface AnnotatedContinuation {
        @LLMFunction
        void f(@LLMParam(name = "done") FunctionContinuation<Void> done);
    }

    interface StaticFunction {
        @LLMFunction
        static void f(FunctionContinuation<Void> done) {
        }
    }

    interface LinkedToItself {
        @LLMFunction(linkedTool = "f")
        void f(FunctionContinuation<Void> done);
    }

    @Test
    void interfacesCompiledAtTheSameTimeDoNotDisturbEachOther() throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
            List<Future<List<FunctionDefinition>>> compiled = new ArrayList<>();
            for (int i = 0; i < 400; i++) {
                compiled.add(threads.submit(() -> FunctionCompiler.compile(Tools.class)));
            }
            for (Future<List<FunctionDefinition>> one : compiled) {
                assertThat(one.get()).hasSameSizeAs(FunctionCompiler.compile(Tools.class));
            }
        }
    }

    @Test
    void unusableMethodsAreRefused() {
        assertThatThrownBy(() -> FunctionCompiler.compile(String.class)).hasMessageContaining("not an interface");
        assertThatThrownBy(() -> FunctionCompiler.compile(DuplicateParameter.class)).hasMessageContaining("used twice");
        assertThatThrownBy(() -> FunctionCompiler.compile(AnnotatedContinuation.class)).hasMessageContaining("FunctionContinuation");
        assertThatThrownBy(() -> FunctionCompiler.compile(StaticFunction.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FunctionCompiler.compile(LinkedToItself.class)).hasMessageContaining("Linked tool");
        assertThatThrownBy(() -> FunctionCompiler.compile(Recursive.class)).hasMessageContaining("circular reference");
    }
}
