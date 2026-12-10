/** Texts of the extraction part of the client (see i18n/de.ts for which files belong here). */
export const extractionDe = {
  modal: {
    reviewTitle: "Fertigkeiten prüfen",
    failedTitle: "Analyse fehlgeschlagen",
    runningTitle: "Kursmaterialien werden analysiert",
    reviewSubtitle:
      "Übernehmen, umbenennen oder verwerfen Sie jede gefundene Fertigkeit, gruppiert nach Thema.",
    runningSubtitle:
      "Das läuft einmal pro Upload. Danach können Sie alles prüfen und anpassen.",
  },
  progress: {
    statusUnavailable: "Der Server ist für den Fortschritt nicht erreichbar. Neuer Versuch läuft …",
  },
  failure: {
    courseUnavailable: "Der Kurs ist nicht verfügbar.",
    alreadyRunning: "Eine andere Analyse oder ein Neuaufbau des Themenbaums läuft bereits. Bitte warten Sie.",
    treeRetryFailed:
      "Der Themenbaum konnte nicht neu aufgebaut werden. Die gefundenen Lernziele bleiben gespeichert.",
    restartFailed: "Die Analyse konnte nicht neu gestartet werden.",
    sessionsFailed: (n: number) =>
      n === 1
        ? "Eine Sitzung konnte nicht analysiert werden. Es wurde kein unvollständiger Themenbaum gespeichert."
        : `${n} Sitzungen konnten nicht analysiert werden. Es wurde kein unvollständiger Themenbaum gespeichert.`,
    extractionFailed: "Analyse fehlgeschlagen.",
    rebuildingTree: "Themenbaum wird aufgebaut …",
    retrying: "Neuer Versuch …",
    retryTree: "Themenbaum neu aufbauen",
    retryExtraction: "Analyse wiederholen",
  },
  review: {
    updateFailed: "Die Fertigkeit konnte nicht aktualisiert werden.",
    renameFailed: "Umbenennen fehlgeschlagen.",
    acceptAllFailed: "Nicht alle Fertigkeiten dieses Themas konnten übernommen werden.",
    removeFailed: "Entfernen fehlgeschlagen.",
    sessionsFailed: (n: number) =>
      n === 1
        ? "Eine Sitzung konnte nicht analysiert werden und hat keine Fertigkeiten beigetragen. "
        : `${n} Sitzungen konnten nicht analysiert werden und haben keine Fertigkeiten beigetragen. `,
    droppedOutcomes: (n: number) =>
      n === 1
        ? "Eine gefundene Fertigkeit oder ein Wissenselement hat die Prüfung nicht bestanden und wurde ausgelassen. "
        : `${n} gefundene Fertigkeiten oder Wissenselemente haben die Prüfung nicht bestanden und wurden ausgelassen. `,
    addMissingLater: "Was fehlt, können Sie danach in der Tabelle ergänzen.",
    skillsByTopic: "Fertigkeiten nach Thema",
    acceptedCount: (accepted: number, total: number) => `${accepted} von ${total} übernommen`,
    loading: "Fertigkeiten werden geladen …",
    empty: "Für diesen Kurs wurden keine Fertigkeiten gefunden.",
    missingTopic: "Fehlt ein Thema?",
    missingTopicHint:
      "Benennen Sie es und fügen Sie es so hinzu, lassen Sie seine Fertigkeiten mit KI erzeugen oder finden Sie es in den Folien.",
    missingTopicPlaceholder: "Fehlendes Thema benennen …",
    done: "Fertig",
  },
  rows: {
    generatedAs: (text: string) => `Erzeugt als: ${text}`,
    edited: "Bearbeitet",
    removeTopic: "Dieses Thema entfernen?",
    removeTopicAndBeneath: "Das Thema und alles darunter entfernen?",
    removing: "Wird entfernt …",
    remove: "Entfernen",
    renameTopic: "Dieses Thema umbenennen",
    accepting: "Wird übernommen …",
    acceptAll: "Alle übernehmen",
    allAccepted: "Alle übernommen",
    dismissTopicTitle: "Dieses Thema und alles darunter aus dem Kurs entfernen",
    dismiss: "Verwerfen",
    addedByYou: "Von Ihnen hinzugefügt",
    aiAdded: "Von KI hinzugefügt",
    // The review rows only hold skills and sub-skills, both feminine in German ("diese").
    removeItemAndBeneath: (noun: string) => `Diese ${noun} und alles darunter entfernen?`,
    removeItem: (noun: string) => `Diese ${noun} entfernen?`,
    renameItem: (noun: string) => `Diese ${noun} umbenennen`,
    acceptedUndoTitle: "Übernommen – klicken zum Rückgängigmachen",
    undoAccept: "Übernahme rückgängig machen",
    accepted: "Übernommen",
    accept: "Übernehmen",
    dismissItemTitle: (noun: string) => `Diese ${noun} aus dem Kurs entfernen`,
  },
};

export const extractionEn: typeof extractionDe = {
  modal: {
    reviewTitle: "Review your skills",
    failedTitle: "Analysis failed",
    runningTitle: "Analyzing course materials",
    reviewSubtitle: "Accept, rename or dismiss each skill we extracted, grouped by topic.",
    runningSubtitle: "This runs once per upload. You can review and adjust everything afterwards.",
  },
  progress: {
    statusUnavailable: "Cannot reach the server for the progress. Still trying…",
  },
  failure: {
    courseUnavailable: "Course is unavailable.",
    alreadyRunning: "Another extraction or tree rebuild is already running. Please wait.",
    treeRetryFailed: "Could not rebuild the Topic tree. The extracted goals are still saved.",
    restartFailed: "Could not restart the extraction.",
    sessionsFailed: (n: number) =>
      n === 1
        ? "One session could not be analysed. No partial Topic tree was saved."
        : `${n} sessions could not be analysed. No partial Topic tree was saved.`,
    extractionFailed: "Extraction failed.",
    rebuildingTree: "Rebuilding tree…",
    retrying: "Retrying…",
    retryTree: "Retry Topic tree",
    retryExtraction: "Retry extraction",
  },
  review: {
    updateFailed: "Could not update the skill.",
    renameFailed: "Could not rename it.",
    acceptAllFailed: "Could not accept every skill of this topic.",
    removeFailed: "Could not remove it.",
    sessionsFailed: (n: number) =>
      n === 1
        ? "One session could not be analysed and contributed no skills. "
        : `${n} sessions could not be analysed and contributed no skills. `,
    droppedOutcomes: (n: number) =>
      n === 1
        ? "One extracted skill or knowledge item failed validation and was left out. "
        : `${n} extracted skills or knowledge items failed validation and were left out. `,
    addMissingLater: "You can add anything that is missing afterwards in the table.",
    skillsByTopic: "Skills by topic",
    acceptedCount: (accepted: number, total: number) => `${accepted} of ${total} accepted`,
    loading: "Loading skills…",
    empty: "No skills were extracted for this course.",
    missingTopic: "Missing a topic?",
    missingTopicHint:
      "Name it, then add it as is, generate its skills with AI, or find it in the slides.",
    missingTopicPlaceholder: "Name a topic that is missing…",
    done: "Done",
  },
  rows: {
    generatedAs: (text: string) => `Generated as: ${text}`,
    edited: "Edited",
    removeTopic: "Remove this topic?",
    removeTopicAndBeneath: "Remove it and everything beneath it?",
    removing: "Removing…",
    remove: "Remove",
    renameTopic: "Rename this topic",
    accepting: "Accepting…",
    acceptAll: "Accept all",
    allAccepted: "All accepted",
    dismissTopicTitle: "Remove this topic and everything beneath it from the course",
    dismiss: "Dismiss",
    addedByYou: "Added by you",
    aiAdded: "AI added",
    removeItemAndBeneath: (noun: string) => `Remove this ${noun} and everything beneath it?`,
    removeItem: (noun: string) => `Remove this ${noun}?`,
    renameItem: (noun: string) => `Rename this ${noun}`,
    acceptedUndoTitle: "Accepted — click to undo",
    undoAccept: "Undo accept",
    accepted: "Accepted",
    accept: "Accept",
    dismissItemTitle: (noun: string) => `Remove this ${noun} from the course`,
  },
};
