package com.event.tickets.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Stages of an important action")
class StagesTest {

    @Test
    @DisplayName("received, the marks in order, done")
    void success(CapturedOutput output) {
        String result = Stages.run("TEST_OK", "userId=1", () -> {
            Stages.mark("HALF_WAY");
            return "saved";
        });
        assertThat(result).isEqualTo("saved");
        assertThat(output.getOut()).containsSubsequence("TEST_OK RECEIVED userId=1", "TEST_OK HALF_WAY", "TEST_OK DONE");
    }

    @Test
    @DisplayName("a failure names its kind and not its message, and the action is closed")
    void failure(CapturedOutput output) {
        assertThatThrownBy(() -> Stages.run("TEST_BAD", "userId=2", () -> {
            throw new IllegalStateException("code SECRET-CODE is used");
        })).isInstanceOf(IllegalStateException.class);
        Stages.mark("AFTER_THE_END");
        assertThat(output.getOut()).contains("TEST_BAD FAILED IllegalStateException")
                .doesNotContain("SECRET-CODE", "AFTER_THE_END", "TEST_BAD DONE");
    }
}
