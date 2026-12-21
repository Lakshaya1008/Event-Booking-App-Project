package com.event.tickets;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableJpaAuditing
@EnableScheduling
@EnableAsync // needed for @Async (e.g. EventCancellationNotifier) to run in the background
@SpringBootApplication
public class EventBookingAppApplication {

    public static void main(String[] args) {
        SpringApplication.run(EventBookingAppApplication.class, args);
    }
}