/**
 * Names of the Topic tree's tiers, the Bloom and SOLO levels, goal kinds and coverage, shared by
 * every view that shows a goal. The keys are the client's `TreeRole`s and the API's enum values,
 * which never change with the language.
 */
export const goalsDe = {
  tiers: {
    topic: "Thema",
    skill: "Fertigkeit",
    subSkill: "Teilfertigkeit",
    knowledge: "Wissen",
  },
  /** "1 Teilfertigkeit", "7 Teilfertigkeiten", "7 Wissen" (German nouns keep their capital). */
  tierNoun: {
    topic: (n: number): string => (n === 1 ? "Thema" : "Themen"),
    skill: (n: number): string => (n === 1 ? "Fertigkeit" : "Fertigkeiten"),
    subSkill: (n: number): string => (n === 1 ? "Teilfertigkeit" : "Teilfertigkeiten"),
    knowledge: () => "Wissen",
  } as Record<"topic" | "skill" | "subSkill" | "knowledge", (n: number) => string>,
  bloom: {
    REMEMBER: "Erinnern",
    UNDERSTAND: "Verstehen",
    APPLY: "Anwenden",
    ANALYZE: "Analysieren",
    EVALUATE: "Bewerten",
    CREATE: "Erschaffen",
  } as Record<string, string>,
  bloomDesc: {
    REMEMBER: "Fakten und Grundbegriffe abrufen.",
    UNDERSTAND: "Ideen oder Konzepte erklären.",
    APPLY: "Wissen in neuen Situationen nutzen.",
    ANALYZE: "Ideen zerlegen und Zusammenhänge herstellen.",
    EVALUATE: "Eine Haltung oder ein Urteil begründen.",
    CREATE: "Neue oder eigene Arbeiten hervorbringen.",
  } as Record<string, string>,
  solo: {
    PRESTRUCTURAL: "Prästrukturell",
    UNISTRUCTURAL: "Unistrukturell",
    MULTISTRUCTURAL: "Multistrukturell",
    RELATIONAL: "Relational",
    EXTENDED_ABSTRACT: "Erweitert abstrakt",
  } as Record<string, string>,
  soloDesc: {
    PRESTRUCTURAL: "Verfehlt den Kern; kein echtes Verständnis.",
    UNISTRUCTURAL: "Erfasst einen relevanten Aspekt.",
    MULTISTRUCTURAL: "Mehrere Aspekte, aber unverbunden.",
    RELATIONAL: "Verbindet Aspekte zu einem stimmigen Ganzen.",
    EXTENDED_ABSTRACT: "Überträgt auf neue Zusammenhänge.",
  } as Record<string, string>,
  /** Goal kinds, plus the two synthetic kinds the table derives from how a goal came about. */
  kind: {
    EXPLICIT: "Explizit",
    IMPLICIT: "Implizit",
    AI_INFERRED: "KI-erschlossen",
    MANUAL: "Manuell",
  } as Record<string, string>,
  coverage: {
    lecture: "Vorlesung",
    exercise: "Übung",
    both: "Beides",
    exam: "Prüfung",
    lectureOnly: "Nur Vorlesung",
    exerciseOnly: "Nur Übung",
  },
  documentKind: {
    LECTURE: "Vorlesung",
    EXERCISE: "Übung",
  } as Record<string, string>,
  /** The short form of the AI badge. */
  aiShort: "KI",
  /** Tooltips of an exercise sub-skill whose Bloom level does not fit the topic's lectures. */
  flags: {
    belowLectures: (exercise: string, lectures: string) =>
      `Die Übung übt das auf der Stufe ${exercise}, die Vorlesungen dieses Themas beanspruchen aber ${lectures}.`,
    aboveLectures: (exercise: string, lectures: string) =>
      `Die Übung verlangt ${exercise}, die Vorlesungen dieses Themas gehen aber nie über ${lectures} hinaus.`,
  },
};

export const goalsEn: typeof goalsDe = {
  tiers: {
    topic: "Topic",
    skill: "Skill",
    subSkill: "Sub-skill",
    knowledge: "Knowledge",
  },
  tierNoun: {
    topic: (n: number) => (n === 1 ? "topic" : "topics"),
    skill: (n: number) => (n === 1 ? "skill" : "skills"),
    subSkill: (n: number) => (n === 1 ? "sub-skill" : "sub-skills"),
    knowledge: () => "knowledge",
  },
  bloom: {
    REMEMBER: "Remember",
    UNDERSTAND: "Understand",
    APPLY: "Apply",
    ANALYZE: "Analyze",
    EVALUATE: "Evaluate",
    CREATE: "Create",
  },
  bloomDesc: {
    REMEMBER: "Recall facts and basic concepts.",
    UNDERSTAND: "Explain ideas or concepts.",
    APPLY: "Use knowledge in new situations.",
    ANALYZE: "Break ideas apart and draw connections.",
    EVALUATE: "Justify a stance or judgement.",
    CREATE: "Produce new or original work.",
  },
  solo: {
    PRESTRUCTURAL: "Prestructural",
    UNISTRUCTURAL: "Unistructural",
    MULTISTRUCTURAL: "Multistructural",
    RELATIONAL: "Relational",
    EXTENDED_ABSTRACT: "Extended Abstract",
  },
  soloDesc: {
    PRESTRUCTURAL: "Misses the point; no real grasp.",
    UNISTRUCTURAL: "Grasps one relevant aspect.",
    MULTISTRUCTURAL: "Several aspects, but in isolation.",
    RELATIONAL: "Integrates aspects into a coherent whole.",
    EXTENDED_ABSTRACT: "Generalises beyond to new contexts.",
  },
  kind: {
    EXPLICIT: "Explicit",
    IMPLICIT: "Implicit",
    AI_INFERRED: "AI-inferred",
    MANUAL: "Manual",
  },
  coverage: {
    lecture: "Lecture",
    exercise: "Exercise",
    both: "Both",
    exam: "Exam",
    lectureOnly: "Lecture only",
    exerciseOnly: "Exercise only",
  },
  documentKind: {
    LECTURE: "Lecture",
    EXERCISE: "Exercise",
  },
  aiShort: "AI",
  flags: {
    belowLectures: (exercise: string, lectures: string) =>
      `The exercise practises this at ${exercise}, while the lectures of this topic claim ${lectures}.`,
    aboveLectures: (exercise: string, lectures: string) =>
      `The exercise asks for ${exercise}, while the lectures of this topic never go beyond ${lectures}.`,
  },
};
