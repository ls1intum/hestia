import { TREE_ROLE_META, type TreeRole } from "../lib/goals.ts";
import { useI18n } from "../hooks/use-language.tsx";

/** Pill naming a node's role in the Topic tree, tinted in the role's colour. */
export function RoleBadge({ role }: { role: TreeRole }) {
  const meta = TREE_ROLE_META[role];
  return (
    <span
      className="inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-semibold"
      style={{
        color: meta.color,
        backgroundColor: `color-mix(in srgb, ${meta.color} 15%, transparent)`,
      }}
    >
      {meta.label}
    </span>
  );
}

/** Red pill flagging a goal the instructor accepted as an AI suggestion (WIZARD_AI_SUBTREE). */
export function AiInferredBadge({ compact = false }: { compact?: boolean } = {}) {
  const { t } = useI18n();
  return (
    <span
      className="inline-flex items-center rounded-full px-2 py-0.5 text-xs font-semibold"
      style={{
        // Pure danger on its own tint stays under AA; a quarter of text colour lifts it to ~5:1.
        color: "color-mix(in srgb, var(--hestia-danger) 75%, var(--hestia-text))",
        backgroundColor: "color-mix(in srgb, var(--hestia-danger) 15%, transparent)",
      }}
    >
      {compact ? t.goals.aiShort : t.goals.kind.AI_INFERRED}
    </span>
  );
}

/** Amber pill flagging a goal the instructor added manually (USER_CREATED). */
export function ManualBadge() {
  const { t } = useI18n();
  return (
    <span
      className="inline-flex items-center rounded-full px-2 py-0.5 text-xs font-semibold"
      style={{
        color: "var(--hestia-warning-text)",
        backgroundColor: "color-mix(in srgb, var(--hestia-warning) 15%, transparent)",
      }}
    >
      {t.goals.kind.MANUAL}
    </span>
  );
}
