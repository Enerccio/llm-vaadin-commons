package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.model.impl.Gpu;
import com.github.enerccio.llm.commons.domain.service.GpuService;
import com.github.enerccio.llm.commons.domain.service.gpu.CardArbiterEndpoint;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/** A GPU of the Admin page: its name, whether it is used outside this application too, and its card arbiter (gpu-control's lease). */
@Configurable(preConstruction = true)
public class GpuDialog extends Dialog {

    @Autowired
    private Localization loc;

    @Autowired
    private GpuService gpuService;

    /** A dialog that edits the GPU; {@code onSave} runs after it was saved. */
    public GpuDialog(Gpu gpu, Runnable onSave) {
        setHeaderTitle(loc.getValue(L.LABEL_GPU));
        setWidth("min(520px, 95vw)");
        TextField name = new TextField(loc.getValue(L.LABEL_NAME));
        name.setWidthFull();
        name.setRequired(true);
        name.setValue(StringUtils.defaultString(gpu.getName()));
        Checkbox usedOutside = new Checkbox(loc.getValue(L.LABEL_USED_OUTSIDE_THIS_APPLICATION), gpu.isUsedOutside());
        Span help = new Span(loc.getValue(L.HELP_GPU_USED_OUTSIDE));
        help.addClassName(CssStyles.HINT_TEXT);
        TextField arbiter = new TextField(loc.getValue(L.LABEL_CARD_ARBITER));
        arbiter.setWidthFull();
        arbiter.setPlaceholder("wss://gpu-control:8000/gpu/lease");
        arbiter.setValue(StringUtils.defaultString(gpu.getArbiterUrl()));
        PasswordField token = new PasswordField(loc.getValue(L.LABEL_CARD_ARBITER_TOKEN));
        token.setWidthFull();
        token.setValue(StringUtils.defaultString(gpu.getArbiterToken()));
        Span arbiterHelp = new Span(loc.getValue(L.HELP_GPU_CARD_ARBITER));
        arbiterHelp.addClassName(CssStyles.HINT_TEXT);
        VerticalLayout content = new VerticalLayout(name, usedOutside, help, arbiter, token, arbiterHelp);
        content.setPadding(false);
        add(content);

        Button save = new Button(loc.getValue(L.LABEL_SAVE), _ -> {
            if (StringUtils.isBlank(name.getValue())) {
                name.setInvalid(true);
                return;
            }
            String address = arbiter.getValue().strip();
            if (!address.isEmpty()) {
                try {
                    new CardArbiterEndpoint(address, null, null).leaseUri();
                } catch (IllegalArgumentException e) {
                    arbiter.setErrorMessage(e.getMessage());
                    arbiter.setInvalid(true);
                    return;
                }
            }
            try {
                gpu.setName(name.getValue().strip());
                gpu.setUsedOutside(usedOutside.getValue());
                gpu.setArbiterUrl(address.isEmpty() ? null : address);
                gpu.setArbiterToken(StringUtils.isBlank(token.getValue()) ? null : token.getValue().strip());
                gpuService.saveGpu(gpu);
                close();
                onSave.run();
            } catch (Exception e) {
                UIUtils.internalServerError(loc, e);
            }
        });
        save.setThemeName("primary");
        getFooter().add(new Button(loc.getValue(L.LABEL_CANCEL), _ -> close()), save);
        DialogFocus.onOpen(this, name);
        DialogShortcuts.submitWith(save, name, arbiter, token);
    }
}
