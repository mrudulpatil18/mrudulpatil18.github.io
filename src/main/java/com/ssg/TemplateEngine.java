package com.ssg;

import java.util.Map;

class TemplateEngine {
    private final String template;

    TemplateEngine(String template) {
        this.template = template;
    }

    public static TemplateEngine fromString(String template) {
        return new TemplateEngine(template);
    }

    String render(Map<String, String> replacements) {
        String result = template;
        for (var entry : replacements.entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", entry.getValue());
        }
        return result;
    }
}
