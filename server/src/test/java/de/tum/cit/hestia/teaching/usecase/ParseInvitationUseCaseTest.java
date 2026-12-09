package de.tum.cit.hestia.teaching.usecase;

import de.tum.cit.hestia.teaching.dto.InvitationDetailsDto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ParseInvitationUseCaseTest {

    private static InvitationDetailsDto raw(String type, String date, String start, String end, Integer duration, Integer participants) {
        return new InvitationDetailsDto(" Prompting in der Lehre ", type, date, start, end, duration, participants, "", "null", null);
    }

    @Test
    void derivesTheDurationFromTheTimeRange() {
        InvitationDetailsDto d = ParseInvitationUseCase.clean(raw("Workshop", "2027-03-12", "9:30", "17.00", 60, 25));
        assertEquals("09:30", d.startTime());
        assertEquals("17:00", d.endTime());
        assertEquals(450, d.duration());
        assertEquals("workshop", d.sessionType());
        assertEquals("2027-03-12", d.date());
        assertEquals("Prompting in der Lehre", d.title());
        assertEquals(25, d.participants());
    }

    @Test
    void dropsValuesInTheWrongFormat() {
        InvitationDetailsDto d = ParseInvitationUseCase.clean(raw("Vortrag", "12. März", "morgens", null, 90, -3));
        assertNull(d.sessionType());
        assertNull(d.date());
        assertNull(d.startTime());
        assertEquals(90, d.duration());
        assertNull(d.participants());
        assertNull(d.studentBackground());
        assertNull(d.location());
    }

    @Test
    void anEndBeforeTheStartIsNoRange() {
        InvitationDetailsDto d = ParseInvitationUseCase.clean(raw(null, null, "14:00", "10:00", null, 900));
        assertEquals("14:00", d.startTime());
        assertNull(d.endTime());
        assertNull(d.duration());
        assertEquals(500, d.participants());
    }

    @Test
    void noAnswerGivesNoValues() {
        InvitationDetailsDto d = ParseInvitationUseCase.clean(null);
        assertNull(d.title());
        assertNull(d.duration());
    }
}
