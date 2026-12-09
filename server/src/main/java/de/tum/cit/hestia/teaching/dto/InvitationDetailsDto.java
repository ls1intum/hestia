package de.tum.cit.hestia.teaching.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What an invitation states about a session (POST /api/workshop/parse-invitation). Every field is
 * null when the invitation does not state it; the client then keeps the form's value.
 *
 * @param date      YYYY-MM-DD
 * @param startTime HH:mm
 * @param endTime   HH:mm
 * @param duration  minutes; derived from start and end time when both are given
 * @param notes     other content that matters for planning (the topic in more detail, wishes)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InvitationDetailsDto(
        String title,
        String sessionType,
        String date,
        String startTime,
        String endTime,
        Integer duration,
        Integer participants,
        String studentBackground,
        String location,
        String notes
) {}
