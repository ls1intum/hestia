package de.tum.cit.hestia.teaching.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

/**
 * Reads the text of a PDF a lecturer adds as their own material for a session. Nothing is stored:
 * the text goes back to the wizard, which sends it with the session's settings to the generation.
 */
@Service
public class MaterialTextService {

    /** The longest material the wizard sends to the generation; longer text is cut. */
    public static final int MAX_MATERIAL_CHARS = 20_000;
    public static final long MAX_PDF_BYTES = 20L * 1024 * 1024;
    /** Pages read at most; the material is cut at MAX_MATERIAL_CHARS anyway. */
    static final int MAX_PAGES = 60;

    public String pdfText(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file is empty.");
        }
        if (pdf.length > MAX_PDF_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The PDF is too large (at most 20 MB).");
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(Math.min(doc.getNumberOfPages(), MAX_PAGES));
            String text = stripper.getText(doc)
                    .replace("\r\n", "\n")
                    .replaceAll("[ \t]+\n", "\n")
                    .replaceAll("\n{3,}", "\n\n")
                    .trim();
            return text.length() > MAX_MATERIAL_CHARS ? text.substring(0, MAX_MATERIAL_CHARS) : text;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file could not be read as a PDF.");
        }
    }
}
