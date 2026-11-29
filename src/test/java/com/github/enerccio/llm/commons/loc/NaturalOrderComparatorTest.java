package com.github.enerccio.llm.commons.loc;

import org.junit.jupiter.api.Test;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link NaturalOrderComparator}: the numbers in texts by value, the rest by the collator. */
class NaturalOrderComparatorTest {

    private final NaturalOrderComparator comparator = new NaturalOrderComparator(Collator.getInstance(Locale.ENGLISH));

    private List<String> sorted(String... texts) {
        List<String> list = new ArrayList<>(List.of(texts));
        list.sort(comparator);
        return list;
    }

    @Test
    void numbersAreOrderedByValue() {
        assertThat(sorted("item 10", "item 2", "item 1")).containsExactly("item 1", "item 2", "item 10");
        assertThat(sorted("chapter 100", "chapter 20b", "chapter 20a", "chapter 3")).containsExactly("chapter 3", "chapter 20a",
                "chapter 20b", "chapter 100");
    }

    @Test
    void textsWithoutNumbersAndEqualTexts() {
        assertThat(sorted("pear", "apple", "fig")).containsExactly("apple", "fig", "pear");
        assertThat(comparator.compare("same 1", "same 1")).isZero();
        assertThat(comparator.compare("", "a")).isNegative();
    }

    @Test
    void leadingZerosOnlyBreakTies() {
        assertThat(sorted("v010", "v9", "v2")).containsExactly("v2", "v9", "v010");
        assertThat(comparator.compare("x01", "x1")).as("the same value, more zeros after").isPositive();
    }
}
