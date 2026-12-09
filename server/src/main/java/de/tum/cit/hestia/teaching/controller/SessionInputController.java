package de.tum.cit.hestia.teaching.controller;

import de.tum.cit.hestia.core.UploadConfirmation;
import de.tum.cit.hestia.teaching.dto.InvitationDetailsDto;
import de.tum.cit.hestia.teaching.dto.ParseInvitationRequestDto;
import de.tum.cit.hestia.teaching.facade.WorkshopSessionFacade;
import de.tum.cit.hestia.teaching.service.MaterialTextService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * Helpers for filling in the wizard's input steps: reading a pasted invitation and the text of a PDF
 * the lecturer adds as their own material. Neither touches a session, so there is no course check;
 * errors become HTTP answers in {@link ApiExceptionHandler}.
 */
@RestController
@RequestMapping("/api/workshop")
public class SessionInputController {

    private final WorkshopSessionFacade facade;
    private final MaterialTextService materialText;
    private final UploadConfirmation uploadConfirmation;

    public SessionInputController(WorkshopSessionFacade facade, MaterialTextService materialText,
            UploadConfirmation uploadConfirmation) {
        this.facade = facade;
        this.materialText = materialText;
        this.uploadConfirmation = uploadConfirmation;
    }

    /** Extracts title, date, times, participants and more from a pasted invitation (one LLM call). */
    @PostMapping("/parse-invitation")
    public InvitationDetailsDto parseInvitation(@RequestBody ParseInvitationRequestDto request) throws Exception {
        return facade.parseInvitation(request);
    }

    /** Returns the text of an uploaded PDF (own material for the session); nothing is stored. */
    @PostMapping(value = "/material-text", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, String> materialText(@RequestPart("file") MultipartFile file) throws IOException {
        uploadConfirmation.requireConfirmed();
        return Map.of("text", materialText.pdfText(file.getBytes()));
    }
}
