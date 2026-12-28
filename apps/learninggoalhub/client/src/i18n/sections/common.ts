import type { FeedbackTexts } from "../../components/FeedbackButton.tsx";
import { FEEDBACK_TEXTS_DE } from "../../components/FeedbackButton.tsx";

/** Texts shared by many parts of the client: buttons, the header, the legal footer, App.tsx. */
export const commonDe = {
  cancel: "Abbrechen",
  save: "Speichern",
  close: "Schließen",
  back: "Zurück",
  next: "Weiter",
  delete: "Löschen",
  error: "Fehler",
  languageGroup: "Sprache",
  legal: "Rechtliches",
  imprint: "Impressum",
  privacy: "Datenschutz",
  home: "LearningGoalHub-Startseite",
  darkMode: "Zum dunklen Modus wechseln",
  lightMode: "Zum hellen Modus wechseln",
  notFound: {
    title: "Nicht gefunden",
    message: "Diese Seite gibt es nicht.",
    back: "Zurück zu allen Kursen",
  },
  pageFailed: {
    message: "Die Seite konnte nicht geladen werden.",
    reload: "Neu laden",
  },
  login: {
    heading: "Willkommen bei LearningGoalHub",
    text: "Bitte melden Sie sich an, um Ihre Kurse zu sehen und zu verwalten.",
    button: "Mit TUM-Kennung anmelden",
  },
  feedback: FEEDBACK_TEXTS_DE as FeedbackTexts,
};

export const commonEn: typeof commonDe = {
  cancel: "Cancel",
  save: "Save",
  close: "Close",
  back: "Back",
  next: "Next",
  delete: "Delete",
  error: "Error",
  languageGroup: "Language",
  legal: "Legal",
  imprint: "Imprint",
  privacy: "Privacy policy",
  home: "LearningGoalHub home",
  darkMode: "Switch to dark mode",
  lightMode: "Switch to light mode",
  notFound: {
    title: "Not found",
    message: "This page does not exist.",
    back: "Back to all courses",
  },
  pageFailed: {
    message: "The page could not be loaded.",
    reload: "Reload",
  },
  login: {
    heading: "Welcome to LearningGoalHub",
    text: "Please log in to view and manage your courses.",
    button: "Log in with TUM",
  },
  feedback: {
    button: "Feedback",
    title: "Report a wish or a bug",
    thanks: "Thank you! Your feedback has arrived.",
    close: "Close",
    kind: "Type",
    wish: "Wish",
    bug: "Bug",
    bugQuestion: "What happened?",
    wishQuestion: "What would you like?",
    email: "E-mail for a reply (optional)",
    notice:
      "With your message we store the tool, page, course, browser and time. Only the HESTIA team reads it. " +
      "We delete the e-mail address once the report is handled, and the report itself after two years.",
    cancel: "Cancel",
    send: "Send",
    sending: "Sending …",
    tooMany: "You have already sent a lot of feedback today. Please try again tomorrow.",
    invalid: "Please check the text and the e-mail address.",
    failed: "Sending didn't work. Please try again later.",
  },
};
