package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.domain.service.ExtensionService;
import com.github.enerccio.llm.commons.domain.service.OsgiService;
import org.osgi.framework.Bundle;

/** The entry point of an extension bundle: the application calls it when the bundle is loaded and unloaded. */
public interface ApplicationExtension {

    /** Called when the extension is loaded: registers its decorators, menus, services...; {@code parentService} creates its logger. */
    void onExtensionLoad(Bundle bundle, OsgiService parentService, ExtensionService extensionService);

    /** Called when the extension is unloaded: removes what {@link #onExtensionLoad} registered. */
    void onExtensionUnload(Bundle b, OsgiService parentService, ExtensionService extensionService);

}
