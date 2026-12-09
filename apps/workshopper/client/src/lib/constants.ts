import { getT, type Dictionary } from "@/i18n";

export type ActivityMode = "setup" | "lecture" | "practice" | "evaluate" | "summary" | "break";

export const MODE_COLORS: Record<ActivityMode, { border: string; dot: string; bgTint: string; badgeBg: string; badgeText: string }> = {
  setup: {
    border: "var(--hestia-phase-setup)",
    dot: "var(--hestia-phase-setup)",
    bgTint: "color-mix(in srgb, var(--hestia-phase-setup) 6%, transparent)",
    badgeBg: "color-mix(in srgb, var(--hestia-phase-setup) 10%, transparent)",
    badgeText: "var(--hestia-text)",
  },
  lecture: {
    border: "var(--hestia-phase-lecture)",
    dot: "var(--hestia-phase-lecture)",
    bgTint: "color-mix(in srgb, var(--hestia-phase-lecture) 6%, transparent)",
    badgeBg: "color-mix(in srgb, var(--hestia-phase-lecture) 10%, transparent)",
    badgeText: "var(--hestia-text)",
  },
  practice: {
    border: "var(--hestia-phase-practice)",
    dot: "var(--hestia-phase-practice)",
    bgTint: "color-mix(in srgb, var(--hestia-phase-practice) 6%, transparent)",
    badgeBg: "color-mix(in srgb, var(--hestia-phase-practice) 10%, transparent)",
    badgeText: "var(--hestia-text)",
  },
  evaluate: {
    border: "var(--hestia-phase-evaluate)",
    dot: "var(--hestia-phase-evaluate)",
    bgTint: "color-mix(in srgb, var(--hestia-phase-evaluate) 6%, transparent)",
    badgeBg: "color-mix(in srgb, var(--hestia-phase-evaluate) 10%, transparent)",
    badgeText: "var(--hestia-text)",
  },
  summary: {
    border: "var(--hestia-phase-summary)",
    dot: "var(--hestia-phase-summary)",
    bgTint: "color-mix(in srgb, var(--hestia-phase-summary) 6%, transparent)",
    badgeBg: "color-mix(in srgb, var(--hestia-phase-summary) 10%, transparent)",
    badgeText: "var(--hestia-text)",
  },
  break: {
    border: "var(--hestia-phase-break)",
    dot: "var(--hestia-phase-break)",
    bgTint: "color-mix(in srgb, var(--hestia-phase-break) 6%, transparent)",
    badgeBg: "color-mix(in srgb, var(--hestia-phase-break) 10%, transparent)",
    badgeText: "var(--hestia-text)",
  },
};

export const getStepMode = (text: string, parentMode: ActivityMode): ActivityMode => {
  const t = text.toLowerCase();
  if (t.includes("concept map") || /^(?:\d+\s*(?:min|m)[\s—:-]*)?task[:\s]/.test(t)) return "practice";
  if (t.includes("lecture") || t.includes("presentation") || t.includes("explain") || t.includes("concept")) return "lecture";
  if (t.includes("evaluate") || t.includes("understanding check") || t.includes("assessment") || t.includes("assess")) return "evaluate";
  if (t.includes("summary") || t.includes("wrap up") || t.includes("conclusion") || t.includes("abschluss")) return "summary";
  if (t.includes("prompt") || t.includes("question") || t.includes("q&a") || t.includes("quiz") || t.includes("discuss") || t.includes("share") || t.includes("brainstorm") || t.includes("feedback") || t.includes("activity") || t.includes("exercise") || t.includes("practice") || t.includes("role play") || t.includes("simulate")) return "practice";
  if (t.includes("welcome") || t.includes("intro") || t.includes("begrüß")) return "setup";
  if (t.includes("break") || t.includes("pause")) return "break";
  return parentMode;
};

export const getSectionMode = (label: string, defaultMode: ActivityMode): ActivityMode => {
  const l = label.toLowerCase();
  if (l.includes("explain") || l.includes("lecture") || l.includes("instructor") || l.includes("erklär")) return "lecture";
  if (l.includes("evaluate") || l.includes("check") || l.includes("assessment")) return "evaluate";
  if (l.includes("summary") || l.includes("wrap") || l.includes("conclusion") || l.includes("zusammenfass") || l.includes("abschluss")) return "summary";
  if (l.includes("practice") || l.includes("activity") || l.includes("participant") || l.includes("discuss") || l.includes("share") || l.includes("quiz") || l.includes("üb") || l.includes("teilnehm")) return "practice";
  return defaultMode;
};

export const getStepEmoji = (text: string) => {
  const t = text.toLowerCase();
  if (t.includes("concept map")) return "🗺️";
  if (t.includes("lecture") || t.includes("presentation") || t.includes("explain") || t.includes("concept")) return "🧑‍🏫";
  if (t.includes("prompt") || t.includes("question") || t.includes("q&a") || t.includes("quiz")) return "❓";
  if (t.includes("activity") || t.includes("exercise") || t.includes("practice")) return "🛠️";
  if (t.includes("worked problem")) return "📝";
  if (t.includes("debate")) return "⚖️";
  if (t.includes("design sprint") || t.includes("prototype")) return "🚀";
  if (t.includes("discuss") || t.includes("share")) return "💬";
  if (t.includes("brainstorm") || t.includes("ideate")) return "💡";
  if (t.includes("review") || t.includes("feedback") || t.includes("evaluate") || t.includes("wiederhol")) return "✅";
  if (t.includes("welcome") || t.includes("intro") || t.includes("begrüß")) return "👋";
  if (t.includes("wrap") || t.includes("summary") || t.includes("conclusion") || t.includes("abschluss")) return "🏁";
  if (t.includes("break") || t.includes("pause")) return "☕";
  if (t.includes("read") || t.includes("case study")) return "📖";
  if (t.includes("video") || t.includes("watch")) return "🎥";
  if (t.includes("role play") || t.includes("simulate")) return "🎭";
  if (t.includes("icebreaker") || t.includes("game")) return "🎲";
  return "✨";
};

export interface ActivityInfo {
  emoji: string;
  /** The activity's name; stored in drafts and sent to the server, so it is never translated. */
  name: string;
  /** The description in the UI language */
  readonly desc: string;
}

export interface ActivityGroup {
  /** Stable key of the group (English) */
  key: string;
  /** The group's name in the UI language */
  readonly label: string;
  groupEmoji: string;
  activities: ActivityInfo[];
}

type ActivityDescKey = keyof Dictionary["app"]["activityDesc"];

/** A catalogue entry whose description follows the UI language. */
const activity = (emoji: string, name: string, key: ActivityDescKey): ActivityInfo => ({
  emoji,
  name,
  get desc() { return getT().app.activityDesc[key]; },
});

export const ACTIVITY_GROUPS: ActivityGroup[] = [
  {
    key: "Individual",
    get label() { return getT().app.activityGroups[this.key] ?? this.key; },
    groupEmoji: "👤",
    activities: [
      activity("✅", "Quiz / Polls", "quiz"),
      activity("🛠️", "Hands-on Practice", "handsOn"),
      activity("🗺️", "Concept Mapping", "conceptMap"),
      activity("⚡", "Quick Check", "quickCheck"),
      activity("📝", "Worked Problem", "workedProblem"),
    ],
  },
  {
    key: "Pair",
    get label() { return getT().app.activityGroups[this.key] ?? this.key; },
    groupEmoji: "👥",
    activities: [
      activity("🧠", "Think-Pair-Share", "thinkPairShare"),
      activity("🤝", "Peer Review", "peerReview"),
    ],
  },
  {
    key: "Small Group",
    get label() { return getT().app.activityGroups[this.key] ?? this.key; },
    groupEmoji: "👥👥",
    activities: [
      activity("🎭", "Role Play", "rolePlay"),
      activity("🕵️‍♂️", "Case Study", "caseStudy"),
      activity("💡", "Brainstorming", "brainstorming"),
      activity("🚀", "Design Sprint / Prototype Challenge", "designSprint"),
    ],
  },
  {
    key: "Whole Class",
    get label() { return getT().app.activityGroups[this.key] ?? this.key; },
    groupEmoji: "🏛️",
    activities: [
      activity("🗣️", "Group Discussion", "groupDiscussion"),
      activity("🙋‍♀️", "Q&A Session", "qa"),
      activity("⚖️", "Debate", "debate"),
    ],
  },
];

export const getMechanicDescription = (mechanic: string) => {
  const m = String(mechanic).toLowerCase();
  const d = getT().app.activityDesc;
  if (m.includes("concept map")) return d.conceptMap;
  if (m.includes("quick check")) return d.quickCheck;
  if (m.includes("think-pair-share") || m.includes("think pair share")) return d.thinkPairShare;
  if (m.includes("brainstorm")) return d.brainstorming;
  if (m.includes("role play") || m.includes("role-play")) return d.rolePlay;
  if (m.includes("case study")) return d.caseStudy;
  if (m.includes("group discussion") || m.includes("discussion")) return d.groupDiscussion;
  if (m.includes("hands-on practice") || m.includes("practice")) return d.handsOn;
  if (m.includes("quiz") || m.includes("poll")) return d.quiz;
  if (m.includes("peer review") || m.includes("peer feedback")) return d.peerReview;
  if (m.includes("q&a") || m.includes("questions") || m.includes("q & a")) return d.qa;
  if (m.includes("world cafe")) return d.worldCafe;
  if (m.includes("jigsaw")) return d.jigsaw;
  if (m.includes("fishbowl")) return d.fishbowl;
  if (m.includes("gallery walk")) return d.galleryWalk;
  if (m.includes("icebreaker")) return d.icebreaker;
  if (m.includes("snowball")) return d.snowball;
  if (m.includes("worked problem")) return d.workedProblem;
  if (m.includes("debate")) return d.debate;
  if (m.includes("design sprint") || m.includes("prototype challenge")) return d.designSprint;
  return d.fallback;
};
