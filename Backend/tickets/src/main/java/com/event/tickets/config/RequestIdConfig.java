package com.event.tickets.config;

import com.event.tickets.util.RequestIds;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

@Configuration
public class RequestIdConfig {

    /** Spring applies this to @Async work, so it keeps the id of the request that started it. */
    @Bean
    TaskDecorator requestIdTaskDecorator() {
        return RequestIds::carry;
    }
}
