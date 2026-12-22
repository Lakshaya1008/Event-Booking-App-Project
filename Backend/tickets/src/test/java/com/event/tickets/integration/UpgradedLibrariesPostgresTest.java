package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.ExportService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.QrCodeService;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Runs the code paths of libraries that were upgraded and that no other test reaches: the Excel
 * sales report (Apache POI), the PDF ticket (iText) and the generated API documentation (springdoc).
 * Each one checks the produced output, not only that nothing was thrown.
 */
@AutoConfigureMockMvc
@DisplayName("Upgraded libraries produce real output")
class UpgradedLibrariesPostgresTest extends PostgresIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTypeRepository ticketTypeRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private ExportService exportService;
    @Autowired private QrCodeService qrCodeService;
    @Autowired private MockMvc mvc;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    private User organizer;
    private User buyer;
    private Event event;
    private TicketType type;
    private Ticket ticket;

    @BeforeEach
    void setUp() {
        organizer = saveUser("organizer");
        buyer = saveUser("buyer");
        when(keycloakAdminService.getUserRoles(organizer.getId())).thenReturn(List.of("ORGANIZER"));

        event = new Event();
        event.setName("Jazz Night " + UUID.randomUUID().toString().substring(0, 8));
        event.setVenue("Hall");
        event.setStatus(EventStatusEnum.PUBLISHED);
        event.setStart(LocalDateTime.now().plusDays(10));
        event.setEnd(LocalDateTime.now().plusDays(11));
        event.setOrganizer(organizer);
        event.setMaxCapacity(100);
        event = eventRepository.save(event);

        type = new TicketType();
        type.setName("General");
        type.setPrice(new BigDecimal("50.00"));
        type.setTotalAvailable(100);
        type.setEvent(event);
        type = ticketTypeRepository.save(type);

        ticket = new Ticket();
        ticket.setStatus(TicketStatusEnum.PURCHASED);
        ticket.setTicketType(type);
        ticket.setPurchaser(buyer);
        ticket.setOriginalPrice(type.getPrice());
        ticket.setPricePaid(type.getPrice());
        ticket.setDiscountApplied(BigDecimal.ZERO);
        ticket = ticketRepository.save(ticket);
        qrCodeService.generateQrCode(ticket);
    }

    private User saveUser(String prefix) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setName(prefix);
        user.setEmail(prefix + "-" + UUID.randomUUID() + "@test.com");
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        return userRepository.save(user);
    }

    @Test
    @DisplayName("Excel sales report (POI): a valid .xlsx with the event, the totals and the ticket type row")
    void salesReportIsAValidWorkbook() throws Exception {
        byte[] bytes = exportService.generateSalesReportExcel(organizer.getId(), event.getId());

        assertThat(bytes).as("a .xlsx is a zip file").startsWith('P', 'K');
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = workbook.getSheet("Sales Report");
            assertThat(sheet).as("sheet 'Sales Report'").isNotNull();

            StringBuilder cells = new StringBuilder();
            for (Row row : sheet) {
                row.forEach(c -> cells.append(c.toString()).append('|'));
            }
            assertThat(cells.toString())
                    .contains("Event Sales Report")
                    .contains(event.getName())
                    .contains("Total Tickets Sold:")
                    .contains("General");
            // one ticket sold at 50.00: both the count and the revenue are in the sheet
            assertThat(cells.toString()).contains("1.0").contains("50.0");
        }
    }

    @Test
    @DisplayName("PDF ticket (iText): a valid PDF that names the event, the type and the holder")
    void ticketPdfIsAValidPdf() throws Exception {
        byte[] bytes = qrCodeService.generateQrCodePdf(buyer.getId(), ticket.getId());

        assertThat(new String(bytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (PdfDocument pdf = new PdfDocument(new PdfReader(new ByteArrayInputStream(bytes)))) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
            String text = PdfTextExtractor.getTextFromPage(pdf.getPage(1));
            assertThat(text)
                    .contains("Event Ticket QR Code")
                    .contains(event.getName())
                    .contains("General")
                    .contains(ticket.getId().toString());
        }
    }

    @Test
    @DisplayName("API docs (springdoc): the configured /api-docs path returns OpenAPI JSON that lists the real endpoints")
    void apiDocsAreServed() throws Exception {
        String json = mvc.perform(get("/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(json).contains("\"openapi\"").contains("/api/v1/events").contains("/api/v1/tickets");
        mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("API docs: springdoc's default /v3/api-docs is not served, because the app moved it to /api-docs")
    void defaultDocsPathIsNotServed() throws Exception {
        var response = mvc.perform(get("/v3/api-docs")).andReturn().getResponse();

        assertThat(response.getStatus()).isNotEqualTo(200);
        assertThat(response.getContentAsString()).doesNotContain("\"openapi\"");
    }
}
