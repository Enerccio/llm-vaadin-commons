package com.github.enerccio.llm.commons.domain.templates;

import com.github.enerccio.llm.commons.domain.service.TemplateService;
import com.github.enerccio.llm.commons.domain.service.TemplateService.ValidationResult;
import com.github.enerccio.llm.commons.domain.templates.macros.ExpressionEvaluator;
import com.github.enerccio.llm.commons.domain.templates.macros.MacroTranslator;
import com.github.enerccio.llm.commons.domain.templates.macros.Macros;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The templates of the platform ({@code TemplateServiceImpl}, {@code MacroTranslator}, {@code Macros}, {@code MacroHelpers},
 * {@code ExpressionEvaluator}) on a data class of the test's own, without an application's: the bean properties, the macros
 * the platform implements itself (history, time, variables, conditions, random, text, commands) and the validation.
 * Marginalia's {@code MacroRenderingTest} goes through every macro on the story data.
 */
class TemplateMacrosTest extends PlatformTestBase {

    /** 2026-03-15 14:30:45 UTC, a Sunday. */
    private static final Instant NOW = Instant.parse("2026-03-15T14:30:45Z");

    /** The data of a template of the test: two properties and the names of the participants. */
    public static class NoteData extends TemplateData {
        private String title = "Harbour";
        private List<String> items = List.of("rope", "lamp");

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public List<String> getItems() {
            return items;
        }

        @Override
        public String user() {
            return "Alice";
        }

        @Override
        public String character() {
            return "Bob";
        }
    }

    @Autowired
    private TemplateService templateService;

    private NoteData data;
    private final List<String> commands = new ArrayList<>();

    @BeforeEach
    void setUp() {
        data = new NoteData();
        TemplateContext context = data.templateContext();
        context.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
        context.setRandom(new Random(42));
        context.setMessages(new ArrayList<>(List.of("first", "second", "third")));
        context.setInstructions("go to the pier");
        context.setLastInstructions("wait");
        context.setModelName("test-model");
        context.setMaxContextTokens(8000);
        context.setMaxResponseTokens(1000);
        context.setCommandRunner((name, arguments) -> {
            commands.add(name + " " + arguments);
            return "ran " + name;
        });
    }

    private String render(String template) throws Exception {
        return templateService.processTemplate(template, "test", data);
    }

    @Test
    void beanPropertiesAndParticipants() throws Exception {
        assertThat(render("{{title}}: {{user}} and {{char}} ({{group}})")).isEqualTo("Harbour: Alice and Bob (Bob)");
        assertThat(render("{{#each items}}[{{.}}]{{/each}}")).isEqualTo("[rope][lamp]");
        assertThat(render("<USER> meets <BOT>")).isEqualTo("Alice meets Bob");
    }

    @Test
    void htmlIsNotEscapedAndUnknownNamesAreErrors() throws Exception {
        data.setTitle("<b>\"Run\" & hide</b>");

        assertThat(render("{{title}}")).isEqualTo("<b>\"Run\" & hide</b>");
        assertThat(render("[{{noSuchName}}]")).isEqualTo("[Error]");
        assertThat(render("[{{templateContext}}]")).as("the context is not a bean property").isEqualTo("[Error]");
    }

    @Test
    void theHistoryOfTheContext() throws Exception {
        assertThat(render("{{lastMessage}}|{{lastMessageId}}|{{closest-message::2}}|[{{closest-message::9}}]|{{input}}|{{lastUserMessage}}"))
                .isEqualTo("third|2|second|[]|go to the pier|wait");
        assertThat(render("{{model}}|{{maxContextTokens}}|{{maxResponseTokens}}")).isEqualTo("test-model|8000|1000");
    }

    @Test
    void timeFromTheClockOfTheContext() throws Exception {
        assertThat(render("{{time}}|{{date}}|{{weekday}}|{{isodate}}|{{isotime}}"))
                .isEqualTo("2:30 PM|March 15, 2026|Sunday|2026-03-15|14:30");
        assertThat(render("{{time::UTC+2}}|{{datetimeformat::YYYY-MM-DD HH:mm}}")).isEqualTo("4:30 PM|2026-03-15 14:30");
        assertThat(render("{{timeDiff::2026-01-01::2026-01-08}}")).isEqualTo("7 days ago");
    }

    @Test
    void localAndGlobalVariables() throws Exception {
        assertThat(render("{{setvar::hp::10}}{{addvar::hp::5}}{{getvar::hp}}|{{incvar::hp}}|{{hasvar::hp}}|{{deletevar::hp}}{{hasvar::hp}}"))
                .isEqualTo("15|16|true|false");
        render("{{setglobalvar::world::Harbour}}{{setvar::world::local}}");
        assertThat(render("{{getglobalvar::world}}|{{getvar::world}}|{{$world}}|{{.world}}")).isEqualTo("Harbour|local|Harbour|local");
        assertThat(render("{{.n = 1}}{{.n += 2}}{{.n}}|{{.n++}}")).isEqualTo("3|4");
    }

    @Test
    void aForkedContextKeepsItsVariablesApart() throws Exception {
        render("{{setvar::mood::calm}}");
        NoteData other = new NoteData();
        other.setTemplateContext(data.templateContext().fork());

        templateService.processTemplate("{{setvar::mood::angry}}", "other", other);

        assertThat(render("{{getvar::mood}}")).isEqualTo("calm");
    }

    @Test
    void conditionsAndExpressions() throws Exception {
        assertThat(render("{{if user}}yes{{else}}no{{/if}}|{{if !user}}no{{else}}yes{{/if}}|{{if user::short}}")).isEqualTo("yes|yes|short");
        assertThat(render("{{eval::title == \"Harbour\"}}|{{eval::title ~= \"harbour\"}}|{{eval::2 < 3 and not 1 > 2}}"))
                .isEqualTo("true|true|true");
        assertThat(render("{{eval::title == Harbour}}")).as("an unquoted word that is no name").isEqualTo("Error");
        assertThat(render("{{.hp = 20}}{{if {{.hp > 10}} }}above{{else}}below{{/if}}")).isEqualTo("above");
    }

    @Test
    void theEvaluatorAlone() {
        ExpressionEvaluator.Environment environment = new ExpressionEvaluator.Environment() {
            final Map<String, String> values = Map.of("name", "Fiora", "count", "3");

            @Override
            public boolean knows(String name) {
                return values.containsKey(name);
            }

            @Override
            public String value(String name) {
                return values.get(name);
            }

            @Override
            public String variable(TemplateVariables.Scope scope, String name) {
                return "met".equals(name) ? "yes" : "";
            }
        };

        assertThat(ExpressionEvaluator.evaluate("name == \"Fiora\" and .met", environment)).isTrue();
        assertThat(ExpressionEvaluator.evaluate("count >= 3 and not (count > 3)", environment)).isTrue();
        assertThat(ExpressionEvaluator.evaluate(".other or name != \"Fiora\"", environment)).isFalse();
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("(name == \"Fiora\"", environment))
                .isInstanceOf(ExpressionEvaluator.ExpressionException.class);
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("unknown == 1", environment))
                .isInstanceOf(ExpressionEvaluator.ExpressionException.class);
    }

    @Test
    void randomPickAndRollFollowTheContext() throws Exception {
        String first = render("{{pick::a::b::c::d::e}}");
        assertThat(render("{{pick::a::b::c::d::e}}")).as("the same place picks the same").isEqualTo(first);
        assertThat(List.of("a", "b", "c")).contains(render("{{random::a::b::c}}"));
        int roll = Integer.parseInt(render("{{roll::2d6+1}}"));
        assertThat(roll).isBetween(3, 13);
    }

    @Test
    void textMacros() throws Exception {
        assertThat(render("a{{newline}}b{{space::2}}c")).isEqualTo("a\nb  c");
        assertThat(render("{{join::, ::x::y::z}}|{{reverse::abc}}|[{{noop}}]")).as("arguments are trimmed").isEqualTo("x,y,z|cba|[]");
        assertThat(render("{{join::,{{space}}::x::y}}")).isEqualTo("x, y");
        assertThat(render("line\n{{trim}}\nnext")).isEqualTo("linenext");
        assertThat(render("a{{// a comment}}b{{!-- hidden {{user}} --}}c")).isEqualTo("abc");
        assertThat(render("[{{persona}}]")).as("a SillyTavern macro the platform ignores").isEqualTo("[]");
    }

    @Test
    void commandsRunThroughTheRunnerOfTheContext() throws Exception {
        assertThat(render("{{command::greet::Bob::now}}")).isEqualTo("ran greet");
        assertThat(commands).containsExactly("greet [Bob, now]");
    }

    @Test
    void validation() throws Exception {
        assertThat(templateService.isValidTemplate("{{title}} {{#if user}}x{{/if}}", "ok", NoteData.class).isValid()).isTrue();

        ValidationResult broken = templateService.isValidTemplate("{{#if user}}never closed", "broken", NoteData.class);
        assertThat(broken.isValid()).isFalse();
        assertThat(broken.errorMessage()).isNotBlank();

        ValidationResult unknown = templateService.isValidTemplate("{{title}} {{nope}}", "unknown", NoteData.class);
        assertThat(unknown.isValid()).isTrue();
        assertThat(unknown.unknownNames()).containsExactly("nope");
    }

    @Test
    void theTranslatorKeepsLiteralsOutOfTheSource() {
        MacroTranslator.Result result = MacroTranslator.translate("{{setvar::greeting::Hello {{user}}}}{{getvar::greeting}}");

        assertThat(result.source()).contains(MacroTranslator.HELPER_PREFIX).doesNotContain("setvar::");
        assertThat(MacroTranslator.translate("plain text, { braces }").source()).isEqualTo("plain text, { braces }");
        assertThat(Macros.find("getvar")).isNotNull();
        assertThat(Macros.find("GETVAR")).as("names are case-insensitive").isNotNull();
        assertThat(Macros.hints()).isNotEmpty();
    }
}
