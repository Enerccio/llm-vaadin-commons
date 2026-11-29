package com.github.enerccio.llm.commons.ui.components;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.shared.Tooltip;

/**
 * Tiny version text ({@code Name 1.4.0 (93ec118)}, the name and version of {@link BuildInfo#current()}) fixed in the bottom left corner of the page, the details
 * (full commit id, commit and build time) are in its tooltip. It does not take part in the layout.
 */
public class BuildInfoFooter extends Span {

    /** The footer with the version, the commit and the build time of the running application. */
    public BuildInfoFooter() {
        BuildInfo info = BuildInfo.current();
        setText(info.getNamedShortText());
        addClassName(CssStyles.BUILD_INFO_FOOTER);
        Tooltip.forComponent(this).setText(info.getDetailText());
    }

}
