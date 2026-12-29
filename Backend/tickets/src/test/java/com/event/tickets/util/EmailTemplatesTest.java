package com.event.tickets.util;

import com.event.tickets.services.EmailType;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplatesTest {

    private static final Map<String, String> DATA = Map.of("name", "Asha", "event", "<b>Gig</b>",
            "date", "Mon, 18 Jan 2027", "time", "7:00 PM IST", "ticketType", "General", "quantity", "2",
            "paid", "135000", "reference", "r-1");

    @Test
    void everyTypeHasBothForms() {
        for (EmailType type : EmailType.values()) {
            EmailTemplates.Mail mail = EmailTemplates.render(type, DATA, "Calvori", "http://web", "help@x.test");
            assertThat(mail.subject()).isNotBlank();
            assertThat(mail.text()).startsWith("Hello Asha,").contains("You're getting this", "help@x.test");
            assertThat(mail.html()).contains("Calvori").doesNotContain("<b>Gig");
        }
    }

    @Test
    void moneyIsGroupedTheIndianWay() {
        assertThat(EmailTemplates.rupees(new BigDecimal("135000"))).isEqualTo("₹1,35,000.00");
        assertThat(EmailTemplates.rupees(new BigDecimal("1350"))).isEqualTo("₹1,350.00");
        assertThat(EmailTemplates.rupees(new BigDecimal("999.5"))).isEqualTo("₹999.50");
        assertThat(EmailTemplates.rupees(new BigDecimal("12345678"))).isEqualTo("₹1,23,45,678.00");
    }
}
