import { useMemo, useState } from "react";
import { ListPlus, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { parseGoalList } from "@/lib/goal-list";
import { useI18n } from "@/hooks/use-language";

interface Props {
  /** Adds the goals; with `check`, each is then checked by the AI (a few at a time). */
  onAdd: (goals: string[], check: boolean) => void;
  /** How many goals can still be added (the server's limit per session). */
  remaining: number;
  disabled?: boolean;
}

/** "Mehrere Lernziele einfügen": paste a list, one goal per line; bullets and numbering are removed. */
export function GoalBulkImport({ onAdd, remaining, disabled }: Props) {
  const { t: tr } = useI18n();
  const t = tr.dashboard.bulkImport;
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [check, setCheck] = useState(true);
  const parsed = useMemo(() => parseGoalList(text), [text]);
  const tooMany = parsed.length > remaining;

  const add = () => {
    if (parsed.length === 0) return;
    onAdd(parsed, check);
    setText("");
    setOpen(false);
  };

  if (!open) {
    return (
      <Button type="button" variant="outline" onClick={() => setOpen(true)} className="gap-2 w-full border-dashed" disabled={disabled || remaining <= 0}>
        <ListPlus className="h-4 w-4" /> {t.title}
      </Button>
    );
  }

  return (
    <div className="space-y-2 rounded-lg border border-primary/30 bg-primary/5 p-3">
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm font-medium font-body">{t.title}</p>
        <Button type="button" variant="ghost" size="icon" className="h-7 w-7" onClick={() => setOpen(false)} title={tr.common.close}>
          <X className="h-4 w-4" />
        </Button>
      </div>
      <p className="text-xs text-muted-foreground font-body">
        {t.hint}
      </p>
      <Textarea
        value={text}
        onChange={(e) => setText(e.target.value)}
        placeholder={t.placeholder}
        rows={6}
        disabled={disabled}
        className="font-body text-sm bg-background"
        autoFocus
      />
      <div className="flex flex-wrap items-center justify-between gap-2">
        <label className="flex items-center gap-2 text-xs font-body text-muted-foreground">
          <input type="checkbox" checked={check} onChange={(e) => setCheck(e.target.checked)} className="accent-primary" />
          {t.checkAfter}
        </label>
        <div className="flex items-center gap-3">
          <span className={`text-xs font-body ${tooMany ? "text-destructive" : "text-muted-foreground"}`}>
            {parsed.length === 0 ? t.noneFound
              : tooMany ? t.tooMany(parsed.length, remaining)
              : t.found(parsed.length)}
          </span>
          <Button type="button" size="sm" onClick={add} disabled={disabled || parsed.length === 0 || remaining <= 0}>
            {tooMany ? t.addSome(remaining) : t.add}
          </Button>
        </div>
      </div>
    </div>
  );
}
