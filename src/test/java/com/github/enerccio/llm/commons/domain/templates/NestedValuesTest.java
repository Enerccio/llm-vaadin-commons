package com.github.enerccio.llm.commons.domain.templates;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.TemplateService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A template reads the getters of the objects it is given and the methods of the JDK's types, never a user, a method of an
 * object of the application or reflection.
 */
class NestedValuesTest extends PlatformTestBase {

    @Autowired
    private TemplateService templateService;

    /** An object of the application, as a property of the data. */
    public static class Item {
        boolean changed;
        final User owner = new User();

        public String getName() {
            return "Lamp";
        }

        public User getOwner() {
            return owner;
        }

        public List<String> getTags() {
            return List.of("a", "b");
        }

        public String change() {
            changed = true;
            return "changed";
        }
    }

    public static class ItemData extends TemplateData {
        final Item item = new Item();

        public Item getItem() {
            return item;
        }
    }

    @Test
    void gettersAndTheJdkAreReadTheRestIsNot() throws Exception {
        ItemData data = new ItemData();
        data.item.owner.setLogin("secret-login");

        String out = templateService.processTemplate(
                "[{{item.name}}][{{item.tags.size}}][{{item.owner.login}}][{{item.change}}][{{item.class.name}}]", "t", data);

        assertThat(out).startsWith("[Lamp][2]");
        assertThat(out).doesNotContain("secret-login").doesNotContain("changed").doesNotContain(Item.class.getName());
        assertThat(data.item.changed).as("a method of the application is not called").isFalse();
    }
}
