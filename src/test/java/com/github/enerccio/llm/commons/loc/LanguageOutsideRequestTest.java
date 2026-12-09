package com.github.enerccio.llm.commons.loc;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The UI's work outside a request (a {@code ui.access} from a worker, the cells of a grid sent with a push) is in the
 * session's language: a request keeps the language in the Vaadin session.
 */
class LanguageOutsideRequestTest extends PlatformUITestBase {

    private static final Language JA = Language.of("ja");

    @Autowired
    private SessionPoint sessionPoint;

    @Autowired
    private Localization loc;

    @Test
    void theLanguageOfTheSessionHoldsWithoutARequest() {
        sessionPoint.setLanguage(JA);
        // read in a request: kept in the Vaadin session
        assertThat(loc.getCurrentLanguage()).isEqualTo(JA);

        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        try {
            assertThat(loc.getCurrentLanguage()).isEqualTo(JA);
            assertThat(loc.getValue(L.LABEL_SAVE)).isEqualTo(loc.getValue(JA, L.LABEL_SAVE));
        } finally {
            RequestContextHolder.setRequestAttributes(request);
        }

        sessionPoint.setLanguage(Language.EN);
        assertThat(loc.getCurrentLanguage()).isEqualTo(Language.EN);
        RequestContextHolder.resetRequestAttributes();
        try {
            assertThat(loc.getCurrentLanguage()).as("the change is kept too").isEqualTo(Language.EN);
        } finally {
            RequestContextHolder.setRequestAttributes(request);
        }
    }
}
