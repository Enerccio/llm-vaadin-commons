package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.templates.TemplateData;

import java.util.List;

/** Renders the Handlebars templates of the prompts (with the SillyTavern macros translated) and checks them. */
public interface TemplateService {

    /** Whether the template compiles, with the error when it doesn't. */
    ValidationResult isValidTemplate(String template, String templateName) throws Exception;

    /**
     * Validates template like {@link #isValidTemplate(String, String)} and also reports names the template uses that
     * are not defined for given template data (template variables, shared context properties, argument-less macros
     * and helpers). Such names render as "Error", so they are most likely typos. They are reported in
     * {@link ValidationResult#unknownNames()} and don't make the template invalid.
     *
     * @param dataClass template data the template is rendered with, null skips the unknown names check
     */
    ValidationResult isValidTemplate(String template, String templateName, Class<? extends TemplateData> dataClass) throws Exception;

    /** Renders the template with the data. */
    String processTemplate(String template, String templateName, TemplateData values) throws Exception;

    /**
     * @param unknownNames names that are not defined for the template data and render as "Error" (warnings)
     */
    record ValidationResult(boolean isValid, String errorMessage, List<String> unknownNames) {

        /** A result without unknown names. */
        public ValidationResult(boolean isValid, String errorMessage) {
            this(isValid, errorMessage, List.of());
        }

        /** A result; {@code null} unknown names are none. */
        public ValidationResult {
            unknownNames = unknownNames == null ? List.of() : List.copyOf(unknownNames);
        }

        /** Whether the template uses names that are not defined for its data. */
        public boolean hasWarnings() {
            return !unknownNames.isEmpty();
        }
    }
}
