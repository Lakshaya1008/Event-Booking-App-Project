package com.event.tickets.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Mail mode")
class EmailModeTest {

    @Test
    @DisplayName("a server without MAIL_MODE does not start")
    void mailModeIsRequired() throws IOException {
        assertThat(Files.readAllLines(Path.of("src/main/resources/application.properties")))
                .contains("app.mail.mode=${MAIL_MODE}");
        assertThatThrownBy(() -> new EmailSender(null, null).requireMode()).hasMessageContaining("MAIL_MODE");
    }
}
