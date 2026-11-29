package com.github.enerccio.llm.commons.manual;

import com.github.enerccio.llm.commons.domain.service.manual.ManualHit;
import com.github.enerccio.llm.commons.domain.service.manual.ManualIndex;
import com.github.enerccio.llm.commons.domain.service.manual.ManualPage;
import com.github.enerccio.llm.commons.domain.service.manual.ManualParser;
import com.github.enerccio.llm.commons.domain.service.manual.ManualSection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The manual pages ({@link ManualParser}) and their search ({@link ManualIndex}). */
class ManualParserTest {

    private static final String PAGE = """
            ---
            label: Backups
            order: 10
            ---
            # Database backups

            The administrator keeps copies of the database.

            ## Making a backup

            Press **Back up now**. ![a picture](images/backup.png)

            ### On a schedule

            A cron expression says when.

            ```
            ## not a heading inside a fence
            ```

            <a id="restore"></a>
            ## Wiederherstellen

            The restore swaps the file on the next start. See [the jobs](jobs.md#log).
            """;

    @Test
    void theTitleTheSectionsAndTheirAnchors() {
        ManualPage page = ManualParser.parse("admin/backups.md", PAGE);

        assertThat(page.title()).isEqualTo("Database backups");
        assertThat(page.language()).isEqualTo(ManualPage.ENGLISH);
        assertThat(page.sections()).extracting(ManualSection::heading)
                .contains("Making a backup", "Making a backup > On a schedule", "Wiederherstellen");
        assertThat(page.sections()).extracting(ManualSection::anchor).contains("making-a-backup", "on-a-schedule", "restore");
        assertThat(page.sections()).filteredOn(s -> s.heading().equals("Making a backup > On a schedule"))
                .singleElement().satisfies(s -> assertThat(s.text()).contains("not a heading inside a fence"));
        assertThat(page.text()).doesNotContain("images/backup.png");
    }

    @Test
    void aPageWithoutAHeadingIsTitledByItsLabelOrPath() {
        assertThat(ManualParser.parse("a.md", "---\nlabel: Label\n---\ntext").title()).isEqualTo("Label");
        assertThat(ManualParser.parse("b.md", "just text").title()).isEqualTo("b.md");
        assertThat(ManualParser.parse("c.md", "---\n: broken: [yaml\n---\ntext").title()).isEqualTo("c.md");
    }

    @Test
    void slugsAsRetypeWritesThem() {
        assertThat(ManualParser.slug("Making a backup!")).isEqualTo("making-a-backup");
        assertThat(ManualParser.slug("GPU locks (admin)")).isEqualTo("gpu-locks-admin");
    }

    @Test
    void theSearchPrefersHeadingsAndIgnoresStopWords() {
        ManualPage backups = ManualParser.parse("backups.md", PAGE);
        ManualPage other = ManualParser.parse("other.md", """
                # Other
                ## Colours
                The schedule of the colours is mentioned in passing, schedule schedule.
                """);
        ManualIndex index = new ManualIndex(List.of(backups, other));

        List<ManualHit> hits = index.search("how do I make a backup", 3);

        assertThat(hits).isNotEmpty();
        assertThat(hits.getFirst().section().pagePath()).isEqualTo("backups.md");
        assertThat(index.search("the of and", 3)).as("only stop words").isEmpty();
        assertThat(index.search("backup", 0)).isEmpty();
    }
}
