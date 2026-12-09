package de.tum.cit.hestia.teaching.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Request body for POST /api/workshop/parse-invitation: the pasted invitation text. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ParseInvitationRequestDto(String text) {}
