package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.domain.service.ExtensionService;
import com.github.enerccio.llm.commons.domain.service.OsgiService;
import org.osgi.framework.Bundle;

public interface ApplicationExtension {

    void onExtensionLoad(Bundle bundle, OsgiService parentService, ExtensionService extensionService);

    void onExtensionUnload(Bundle b, OsgiService parentService, ExtensionService extensionService);

}
