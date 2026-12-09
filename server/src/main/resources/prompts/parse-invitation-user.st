Today is {today}. Extract the planning facts from the invitation below.

Rules:
- title: the title or topic of the session, short (max 120 characters), in the language of the invitation.
- sessionType: one of lecture, workshop, exercise, seminar, practical, other; null if unclear.
- date: the date of the session as YYYY-MM-DD; resolve a date without a year relative to today. null if absent.
- startTime, endTime: the start and end of the session as HH:mm (24 hours). Use the times of the session the lecturer runs, not of the whole event, if the text distinguishes them. null if absent.
- duration: the length in minutes, only if the text states a length but no end time; else null.
- participants: the expected number of participants as an integer; for a range take the upper bound. null if absent.
- studentBackground: who the participants are (e.g. study program, semester, prior knowledge, role), max 200 characters. null if absent.
- location: room, building or online platform, max 200 characters. null if absent.
- notes: other content that matters for planning the session itself (the topic in more detail, wishes of the organizers, things participants should take away), max 1500 characters, in the language of the invitation. Leave out greetings, signatures, logistics such as catering or travel, and personal data such as names, e-mail addresses and phone numbers. null if there is nothing.

Invitation:
"""
{invitation}
"""
