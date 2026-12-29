package com.event.tickets.config;

import io.swagger.v3.oas.models.media.Schema;
import java.util.List;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Says in /api-docs which fields of an answer are always there. The website's types are generated
 * from it, so a field marked @Schema(nullable = true) must be handled as missing or null there.
 */
@Configuration
public class OpenApiConfig {

    /** What is sent (request bodies, paging) keeps the rules of its validation annotations. */
    @Bean
    OpenApiCustomizer answersAreRequiredUnlessNullable() {
        return api -> api.getComponents().getSchemas().forEach((name, schema) -> {
            if (!name.endsWith("RequestDto") && !name.equals("Pageable")
                    && schema.getProperties() != null) {
                schema.setRequired(requiredFields(schema.getProperties()));
            }
        });
    }

    @SuppressWarnings("rawtypes")
    private static List<String> requiredFields(Map<String, Schema> properties) {
        return properties.entrySet().stream()
                .filter(field -> !isNullable(field.getValue()))
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
    }

    private static boolean isNullable(Schema<?> field) {
        return Boolean.TRUE.equals(field.getNullable())
                || field.getTypes() != null && field.getTypes().contains("null");
    }
}
