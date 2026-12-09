package de.tum.cit.hestia.teaching.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialTextServiceTest {

    private final MaterialTextService service = new MaterialTextService();

    @Test
    void readsTheTextOfAPdf() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText("Bloom taxonomy: remember, understand, apply");
                content.endText();
            }
            doc.save(out);
        }
        assertTrue(service.pdfText(out.toByteArray()).contains("Bloom taxonomy: remember, understand, apply"));
    }

    @Test
    void refusesWhatIsNoPdf() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.pdfText("no pdf".getBytes()));
        assertEquals(400, e.getStatusCode().value());
    }
}
