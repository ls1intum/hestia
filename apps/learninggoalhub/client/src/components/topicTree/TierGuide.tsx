import { Fragment, type ReactNode } from "react";
import AnchoredPopover from "../AnchoredPopover.tsx";
import Button from "../Button.tsx";
import type { TreeRole } from "../../lib/goals.ts";
import { TierChip } from "./Chips.tsx";
import { InfoIcon, DocumentIcon, GeneratedIcon } from "./icons.tsx";
import { useI18n } from "../../hooks/use-language.tsx";

/**
 * The toolbar's explanation of the four tiers: which are generated to organise the course and which
 * are read from its material, and what the source and coverage cells say about a row.
 */
export function TierGuideMenu({
  open,
  flash,
  onToggleOpen,
  onClose,
}: {
  open: boolean;
  /** Draws the eye to the button right after the first-visit strip folded into it. */
  flash: boolean;
  onToggleOpen: () => void;
  onClose: () => void;
}) {
  const { t } = useI18n();
  const guide = t.tree.tierGuide;
  return (
    <div className="relative">
      <Button
        variant="neutral"
        className={`h-9 ${open ? "border-hestia-primary" : ""} ${
          flash ? "border-hestia-primary shadow-[0_0_0_3px_var(--hestia-primary-muted)]" : ""
        }`}
        aria-expanded={open}
        aria-haspopup="dialog"
        onClick={onToggleOpen}
      >
        <InfoIcon />
        {guide.button}
      </Button>
      {open && (
        <AnchoredPopover
          alignRight
          onClose={onClose}
          className="flex w-96 flex-col overflow-y-auto rounded-lg border border-hestia-border bg-hestia-surface p-4 shadow-lg"
        >
          <div role="dialog" aria-label={guide.dialog} className="flex flex-col gap-3 text-sm text-hestia-text">
            <p className="text-xs leading-snug">
              {guide.intro}
            </p>
            <TierGuideGroup
              icon={<GeneratedIcon />}
              heading={guide.generatedHeading}
              tiers={[
                ["topic", guide.topic],
                ["skill", guide.skill],
              ]}
            />
            <TierGuideGroup
              icon={<DocumentIcon />}
              heading={guide.materialHeading}
              tiers={[
                ["subSkill", guide.subSkill],
                ["knowledge", guide.knowledge],
              ]}
            />
            <ul className="flex flex-col gap-1.5 border-t border-hestia-border pt-3 text-xs leading-snug text-hestia-text-muted">
              <li>
                <b className="font-semibold text-hestia-text">{guide.sourceLabel}</b> {guide.sourceText}
              </li>
              <li>
                <b className="font-semibold text-hestia-text">{guide.coverageLabel}</b> {guide.coverageText}
              </li>
              <li>
                <b className="font-semibold text-hestia-text">{guide.kindLabel}</b> {guide.kindText}
              </li>
            </ul>
          </div>
        </AnchoredPopover>
      )}
    </div>
  );
}

export function TierGuideGroup({
  icon,
  heading,
  tiers,
}: {
  icon: ReactNode;
  heading: string;
  tiers: [TreeRole, string][];
}) {
  return (
    <div className="overflow-hidden rounded-md border border-hestia-border">
      <p className="flex items-center gap-1.5 bg-hestia-text/5 px-3 py-1.5 text-xs font-semibold text-hestia-text-muted">
        {icon}
        {heading}
      </p>
      {tiers.map(([role, text]) => (
        <div key={role} className="grid grid-cols-[5.5rem_1fr] items-start gap-2 border-t border-hestia-border px-3 py-2">
          <span>
            <TierChip role={role} />
          </span>
          <span className="text-xs leading-snug">{text}</span>
        </div>
      ))}
    </div>
  );
}

/** First-visit hint above the table; both of its actions fold it into the toolbar button. */
export function TierGuideStrip({ onOpenGuide, onDismiss }: { onOpenGuide: () => void; onDismiss: () => void }) {
  const { t } = useI18n();
  const guide = t.tree.tierGuide;
  return (
    <div className="flex items-start gap-2.5 rounded-lg border border-[color-mix(in_srgb,var(--hestia-primary)_35%,transparent)] bg-hestia-primary-muted px-3 py-2.5 text-sm text-hestia-text">
      <span className="mt-0.5 text-hestia-primary">
        <InfoIcon />
      </span>
      <p className="min-w-0 flex-1 leading-snug">
        {guide
          .strip((text) => <b className="font-semibold">{text}</b>)
          .map((part, i) => (
            <Fragment key={i}>{part}</Fragment>
          ))}
      </p>
      <div className="flex shrink-0 items-center gap-3">
        <button
          type="button"
          onClick={onOpenGuide}
          className="text-xs font-semibold text-hestia-primary transition hover:text-hestia-primary-hover"
        >
          {guide.button}
        </button>
        <button
          type="button"
          onClick={onDismiss}
          className="text-xs font-semibold text-hestia-primary transition hover:text-hestia-primary-hover"
        >
          {guide.gotIt}
        </button>
      </div>
    </div>
  );
}
