package com.github.enerccio.llm.commons.loc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Every bundle of the library has all keys of {@link L}, and the format placeholders ({@code %s}, {@code %d}) of the
 * translations match the English text, otherwise a translation fails when the text is formatted. An application checks
 * the bundles of its own enums in its own tests.
 */
class BundleCompletenessTest {

    private static final Pattern PLACEHOLDER = Pattern.compile("%[sd]");

    static Stream<Arguments> bundles() {
        return Stream.of(
                Arguments.of("ja", new LocalizationBundleJP()),
                Arguments.of("fr", new LocalizationBundleFR()),
                Arguments.of("es", new LocalizationBundleES()),
                Arguments.of("de", new LocalizationBundleDE()),
                Arguments.of("ko", new LocalizationBundleKO()),
                Arguments.of("it", new LocalizationBundleIT()),
                Arguments.of("cs", new LocalizationBundleCZ()),
                Arguments.of("sk", new LocalizationBundleSK()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bundles")
    void hasEveryKeyAndMatchingPlaceholders(String code, LocalizationBundle bundle) {
        assertEquals(Language.of(code), bundle.getLanguage());
        LocalizationBundleEN en = new LocalizationBundleEN();
        for (L key : L.values()) {
            String text = bundle.getValue(key);
            assertNotNull(text, key.name());
            assertFalse(text.isBlank(), key.name());
            assertEquals(placeholders(en.getValue(key)), placeholders(text), key.name());
        }
    }

    @Test
    void englishHasEveryKey() {
        LocalizationBundleEN en = new LocalizationBundleEN();
        for (L key : L.values()) {
            assertNotNull(en.getValue(key), key.name());
        }
    }

    private static List<String> placeholders(String text) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        List<String> found = new ArrayList<>();
        while (matcher.find()) {
            found.add(matcher.group());
        }
        found.sort(String::compareTo);
        return found;
    }
}
