package com.github.enerccio.llm.commons.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The {@code Range} header of a request ({@link ByteRange}). */
class ByteRangeTest {

    @Test
    void rangesAreCutToTheFile() {
        assertThat(ByteRange.parse("bytes=0-3", 10)).isEqualTo(new ByteRange(0, 3));
        assertThat(ByteRange.parse("bytes=4-", 10)).isEqualTo(new ByteRange(4, 9));
        assertThat(ByteRange.parse("bytes=4-400", 10)).isEqualTo(new ByteRange(4, 9));
        assertThat(ByteRange.parse("bytes=-3", 10)).isEqualTo(new ByteRange(7, 9));
        assertThat(ByteRange.parse("bytes=-300", 10)).isEqualTo(new ByteRange(0, 9));
        assertThat(ByteRange.parse("Bytes = 9 - 9", 10).length()).isEqualTo(1);
    }

    @Test
    void rangesOutOfTheFileAreRefused() {
        assertThat(ByteRange.parse("bytes=10-", 10)).isSameAs(ByteRange.UNSATISFIABLE);
        assertThat(ByteRange.parse("bytes=-0", 10)).isSameAs(ByteRange.UNSATISFIABLE);
        assertThat(ByteRange.parse("bytes=0-", 0)).isSameAs(ByteRange.UNSATISFIABLE);
        assertThat(ByteRange.parse("bytes=-5", 0)).isSameAs(ByteRange.UNSATISFIABLE);
    }

    @Test
    void anythingElseIsTheWholeFile() {
        for (String header : new String[]{null, "", "bytes=", "bytes=-", "bytes=5-2", "bytes=0-1,4-5", "items=0-1", "bytes=a-b",
                "bytes=99999999999999999999-"}) {
            assertThat(ByteRange.parse(header, 10)).as(String.valueOf(header)).isNull();
        }
    }
}
