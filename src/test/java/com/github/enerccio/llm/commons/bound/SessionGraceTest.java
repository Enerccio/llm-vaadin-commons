package com.github.enerccio.llm.commons.bound;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A session without a live page is ended only when it stays so for the grace time (a reload has none for a moment). */
class SessionGraceTest {

    private static final long GRACE = SessionManager.DEFAULT_PAGE_GRACE_MILLIS;

    @Test
    void sessionWithAPageIsKept() {
        SessionInformation sinfo = new SessionInformation();
        assertThat(SessionManager.isDueToEnd(sinfo, true, 1_000, GRACE)).isFalse();
        assertThat(sinfo.withoutPageSince).isZero();
    }

    @Test
    void sessionWithoutAPageIsEndedAfterTheGraceTime() {
        SessionInformation sinfo = new SessionInformation();
        assertThat(SessionManager.isDueToEnd(sinfo, false, 1_000, GRACE)).isFalse();
        assertThat(sinfo.withoutPageSince).isEqualTo(1_000);
        assertThat(SessionManager.isDueToEnd(sinfo, false, 1_000 + GRACE - 1, GRACE)).isFalse();
        assertThat(SessionManager.isDueToEnd(sinfo, false, 1_000 + GRACE, GRACE)).isTrue();
    }

    @Test
    void aNewPageStartsTheClockAgain() {
        SessionInformation sinfo = new SessionInformation();
        assertThat(SessionManager.isDueToEnd(sinfo, false, 1_000, GRACE)).isFalse();
        // the page of the reload
        assertThat(SessionManager.isDueToEnd(sinfo, true, 13_000, GRACE)).isFalse();
        assertThat(SessionManager.isDueToEnd(sinfo, false, 1_000 + GRACE, GRACE)).isFalse();
        assertThat(SessionManager.isDueToEnd(sinfo, false, 1_000 + 2 * GRACE, GRACE)).isTrue();
    }

    @Test
    void noGraceEndsAtOnce() {
        assertThat(SessionManager.isDueToEnd(new SessionInformation(), false, 1_000, 0)).isTrue();
    }
}
