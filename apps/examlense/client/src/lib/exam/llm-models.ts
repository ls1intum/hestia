/**
 * Client-side mirror of the server LLM strategy registries.
 *
 * The server is authoritative for behavior (provider, model id, capability
 * flags) — see `server/src/main/java/app/ai/ParserStrategy.java` and
 * `server/src/main/java/app/ai/SolverStrategy.java`. Unknown ids fall back to
 * the server default at request time, so drift here is low-risk.
 *
 * If you add or rename a model in either server registry, mirror the
 * id/label/description here so the dropdowns stay in sync.
 */

export type LlmModelKind = "parser" | "solver";

export interface LlmModel {
  id: string;
  label: string;
  description?: string;
  /**
   * The reasoning depth this solver runs at, in the provider's own vocabulary.
   * Mirrors `SolverStrategy.defaultThinking`. ExamLense sends no reasoning
   * parameter, so every solve uses the provider's default; this records what
   * that default is. Undefined means the model does not reason by default.
   */
  defaultThinking?: string;
  /**
   * A commercial provider outside TUM (OpenAI, Anthropic, Google): the user must
   * consent before it is used. TUM's open-source models on Logos are not external.
   */
  external?: boolean;
}

export const PARSER_MODELS: LlmModel[] = [
  {
    id: "qwen4-35b-a3b",
    label: "Qwen 4 35B A3B (TUM)",
    description:
      "Open-source vision model served by TUM's Logos gateway; PDF pages rasterized to images.",
    external: false,
  },
  {
    id: "qwen3.8-27b",
    label: "Qwen 3.8 27B (TUM)",
    description:
      "Open-source vision model served by TUM's Logos gateway; PDF pages rasterized to images.",
    external: false,
  },
  {
    id: "gemini-3.5-flash",
    label: "Gemini 3.5 Flash (Google)",
    description:
      "Google Gemini reads the PDF directly (native document parsing, no rasterization).",
    external: true,
  },
  {
    id: "claude-opus-4-8",
    label: "Claude Opus 4.8 (Anthropic)",
    description:
      "Anthropic flagship model; reads the PDF directly with native document input.",
    external: true,
  },
  {
    id: "gpt-5.5",
    label: "GPT-5.5 (OpenAI)",
    description:
      "OpenAI frontier model; reads the PDF directly with native file input.",
    external: true,
  },
];

export const DEFAULT_PARSER_MODEL_ID = "qwen4-35b-a3b";

/**
 * Retired ids, kept only so `parserModelLabel` still names them. The admin
 * Parsing Metrics table groups by the raw `parser_model` recorded on each parse,
 * and those rows outlive the catalog — drop an id here and history renders as a
 * bare slug. The GWDG entries are gone from the server for good (their
 * OpenAI-compatible endpoint was removed); these are labels, not offers.
 */
export const LEGACY_PARSER_MODELS: LlmModel[] = [
  {
    id: "qwen3.6-35b-a3b",
    label: "Qwen 3.6 35B A3B (GWDG)",
    description: "Retired GWDG parser model.",
  },
  {
    id: "gemini-2.5-flash",
    label: "Gemini 2.5 Flash (Google)",
    description: "Legacy Gemini parser model.",
  },
  {
    id: "mistral-large-3-675b-instruct-2512",
    label: "Mistral Large 3 675B (GWDG)",
    description: "Legacy GWDG parser model.",
  },
  {
    id: "gemma-4-31b-it",
    label: "Gemma 4 31B Instruct (GWDG)",
    description: "Legacy GWDG parser model.",
  },
  {
    id: "qwen3.5-397b-a17b",
    label: "Qwen 3.5 397B A17B (GWDG)",
    description: "Legacy GWDG parser model.",
  },
  {
    id: "mistral-large-3-text",
    label: "Mistral Large 3 — Text Only (GWDG)",
    description: "Legacy text-only parser strategy.",
  },
  {
    id: "gemini-2.5-flash-lite",
    label: "Gemini 2.5 Flash-Lite (Google)",
    description: "Legacy Gemini parser model.",
  },
];

export const parserModelLabel = (id: string): string =>
  PARSER_MODELS.find((m) => m.id === id)?.label ??
  LEGACY_PARSER_MODELS.find((m) => m.id === id)?.label ??
  id;

export const SOLVER_MODELS: LlmModel[] = [
  {
    id: "qwen4-35b-a3b",
    label: "Qwen 4 35B A3B (TUM)",
    description: "Open-source vision model served by TUM's Logos gateway; sees figures.",
    defaultThinking: "off",
    external: false,
  },
  {
    id: "gpt-oss-120b",
    label: "GPT-OSS 120B (TUM)",
    description: "Open-weight reasoning model served by TUM's Logos gateway; text only.",
    defaultThinking: "medium",
    external: false,
  },
  {
    id: "qwen3.8-27b",
    label: "Qwen 3.8 27B (TUM)",
    description: "Open-source vision model served by TUM's Logos gateway; sees figures.",
    defaultThinking: "off",
    external: false,
  },
  {
    id: "gemini-3.5-flash",
    label: "Gemini 3.5 Flash (Google)",
    description: "Google Gemini model for fast exam solving.",
    defaultThinking: "medium",
    external: true,
  },
  {
    id: "gpt-5.5",
    label: "GPT-5.5 (OpenAI)",
    description: "OpenAI frontier model for complex reasoning and tool-heavy work.",
    defaultThinking: "medium",
    external: true,
  },
  {
    id: "claude-opus-4-8",
    label: "Claude Opus 4.8 (Anthropic)",
    description:
      "Anthropic flagship model for complex reasoning and long-context work.",
    // Omitting `thinking` on Opus 4.8 runs the model without it.
    defaultThinking: "off",
    external: true,
  },
];

/** Retired ids, kept so historical exams still show a label. See LEGACY_PARSER_MODELS. */
export const LEGACY_SOLVER_MODELS: LlmModel[] = [
  {
    id: "qwen3.6-35b-a3b",
    label: "Qwen 3.6 35B A3B (GWDG)",
    description: "Retired GWDG solver model.",
  },
  {
    id: "gemini-2.5-flash",
    label: "Gemini 2.5 Flash (Google)",
    description: "Legacy Google Gemini solver model.",
  },
  {
    id: "mistral-large-3-675b-instruct-2512",
    label: "Mistral Large 3 675B (GWDG)",
    description: "Legacy GWDG solver model.",
  },
  {
    id: "gemma-4-31b-it",
    label: "Gemma 4 31B Instruct (GWDG)",
    description: "Legacy GWDG solver model.",
  },
  {
    id: "qwen3.5-397b-a17b",
    label: "Qwen 3.5 397B A17B (GWDG)",
    description: "Legacy GWDG solver model.",
  },
];

export const DEFAULT_SOLVER_MODEL_ID = "qwen4-35b-a3b";

export const solverModelLabel = (id: string): string =>
  SOLVER_MODELS.find((m) => m.id === id)?.label ??
  LEGACY_SOLVER_MODELS.find((m) => m.id === id)?.label ??
  id;

/**
 * Models still supported by the backend but intentionally not offered in the
 * UI pickers. The backend catalog may still return them; the dialogs filter
 * them out. Kept out of the arrays above so historical exams that used them
 * still resolve a label.
 */
export const UI_HIDDEN_MODEL_IDS = new Set<string>([
  "gemma-4-31b-it",
  "qwen3.5-397b-a17b",
  "gemini-2.5-flash-lite",
]);

/** Selectable subset of a catalog for the UI pickers. */
export const selectableModels = (models: LlmModel[]): LlmModel[] =>
  models.filter((m) => !UI_HIDDEN_MODEL_IDS.has(m.id));

/** Preferred default if it survived filtering, else the first selectable id. */
export const resolveSelectableDefault = (
  models: LlmModel[],
  preferred?: string,
): string =>
  preferred && models.some((m) => m.id === preferred)
    ? preferred
    : models[0]?.id ?? "";

/**
 * How the solver's reasoning depth is described to the author. The level is not
 * selectable — every solve runs at the model's own default and the evaluation
 * run records it.
 */
export const thinkingLabel = (id: string): string => {
  const known = SOLVER_MODELS.find((m) => m.id === id)?.defaultThinking;
  return known ? `${known} (model default)` : "none";
};
