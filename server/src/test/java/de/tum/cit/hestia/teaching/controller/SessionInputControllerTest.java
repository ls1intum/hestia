package de.tum.cit.hestia.teaching.controller;

import de.tum.cit.hestia.core.UploadConfirmation;
import de.tum.cit.hestia.teaching.dto.InvitationDetailsDto;
import de.tum.cit.hestia.teaching.dto.ParseInvitationRequestDto;
import de.tum.cit.hestia.teaching.facade.WorkshopSessionFacade;
import de.tum.cit.hestia.teaching.service.MaterialTextService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ContextConfiguration(classes = TeachingWebMvcTestConfig.class)
@Import(SessionInputController.class)
@WebMvcTest(
        value = SessionInputController.class,
        excludeAutoConfiguration = {
                org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class,
                org.springframework.boot.autoconfigure.security.saml2.Saml2RelyingPartyAutoConfiguration.class
        }
)
@AutoConfigureMockMvc(addFilters = false)
class SessionInputControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private WorkshopSessionFacade facade;

    @MockitoBean
    private MaterialTextService materialText;

    @MockitoBean
    private UploadConfirmation uploadConfirmation;

    @Test
    void parseInvitationReturnsTheFacadesDetails() throws Exception {
        when(facade.parseInvitation(any(ParseInvitationRequestDto.class))).thenReturn(new InvitationDetailsDto(
                "Prompting", "workshop", "2027-03-12", "09:30", "12:00", 150, 20, null, null, null));

        mvc.perform(post("/workshopper/api/workshop/parse-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Einladung zum Workshop am 12.03.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Prompting"))
                .andExpect(jsonPath("$.duration").value(150))
                .andExpect(jsonPath("$.location").doesNotExist());
    }

    @Test
    void materialTextNeedsTheUploadConfirmation() throws Exception {
        when(materialText.pdfText(any())).thenReturn("Bloom-Taxonomie");
        MockMultipartFile file = new MockMultipartFile("file", "taxonomie.pdf", "application/pdf", new byte[] {1, 2, 3});

        mvc.perform(multipart("/workshopper/api/workshop/material-text").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Bloom-Taxonomie"));
        verify(uploadConfirmation).requireConfirmed();
    }
}
