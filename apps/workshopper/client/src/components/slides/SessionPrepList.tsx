import { useState } from "react";
import { Check, Plus, Trash2 } from "lucide-react";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import type { PrepItem, WorkshopSession } from "@/lib/workshop-generator";
import { newPrepItem, sessionPrepItems } from "@/lib/session-prep";
import { useI18n } from "@/hooks/use-language";

/** A text that becomes a field on double-click; Enter or leaving it saves, Escape cancels. */
function EditableText({ text, onSave, done }: { text: string; onSave: (v: string) => void; done: boolean }) {
  const { t } = useI18n();
  const [draft, setDraft] = useState<string | null>(null);
  if (draft === null) {
    return (
      <span
        className={`flex-1 text-sm leading-snug cursor-text ${done ? "text-muted-foreground line-through" : "text-foreground"}`}
        title={t.timetable.inline.doubleClickToEdit}
        onDoubleClick={() => setDraft(text)}
      >
        {text}
      </span>
    );
  }
  const finish = (save: boolean) => {
    const v = (draft || "").trim();
    setDraft(null);
    if (save && v && v !== text) onSave(v);
  };
  return (
    <input
      autoFocus
      value={draft}
      onChange={e => setDraft(e.target.value)}
      onBlur={() => finish(true)}
      onKeyDown={e => {
        if (e.key === "Enter") { e.preventDefault(); finish(true); }
        if (e.key === "Escape") { e.preventDefault(); finish(false); }
      }}
      className="flex-1 text-sm bg-background border border-primary/60 rounded px-1.5 py-0.5 focus:outline-none focus:ring-1 focus:ring-primary"
    />
  );
}

/**
 * The session prep checklist (Preparation step): items taken from the timetable, plus the
 * lecturer's own items, which can be added, edited (double-click) and deleted. Ticks are saved in
 * `completedTasks`, own items in `prepItems` (both with the session's draft).
 */
export function SessionPrepList({ session, prepItems, completedTasks, onPrepItemsChange, onCompletedTasksChange }: {
  session: WorkshopSession;
  prepItems: PrepItem[];
  completedTasks: string[];
  onPrepItemsChange: (items: PrepItem[]) => void;
  onCompletedTasksChange: (tasks: string[]) => void;
}) {
  const { t } = useI18n();
  const tp = t.timetable.sessionPrep;
  const [newText, setNewText] = useState("");
  const items = sessionPrepItems(session, prepItems);
  const doneCount = items.filter(i => completedTasks.includes(i.taskId)).length;

  const toggle = (taskId: string) => onCompletedTasksChange(completedTasks.includes(taskId)
    ? completedTasks.filter(id => id !== taskId)
    : [...completedTasks, taskId]);

  const add = () => {
    const text = newText.trim();
    if (!text) return;
    onPrepItemsChange([...prepItems, newPrepItem(text)]);
    setNewText("");
  };

  const edit = (id: string, text: string) => onPrepItemsChange(prepItems.map(p => (p.id === id ? { ...p, text } : p)));

  const remove = (id: string, taskId: string) => {
    onPrepItemsChange(prepItems.filter(p => p.id !== id));
    if (completedTasks.includes(taskId)) onCompletedTasksChange(completedTasks.filter(id => id !== taskId));
  };

  return (
    <Card className="border-border/60 shadow-sm">
      <CardHeader>
        <CardTitle className="font-display text-xl">{tp.title}</CardTitle>
        <CardDescription>
          {tp.description(doneCount, items.length)}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <ul className="space-y-2">
          {items.map(item => {
            const done = completedTasks.includes(item.taskId);
            return (
              <li key={item.taskId} className="flex items-start gap-3 group">
                <button
                  type="button"
                  onClick={() => toggle(item.taskId)}
                  aria-pressed={done}
                  aria-label={done ? tp.markOpen : tp.markDone}
                  className={`mt-0.5 shrink-0 flex items-center justify-center w-4 h-4 rounded border transition-colors ${done ? "bg-emerald-500 border-emerald-500 text-white" : "border-[var(--hestia-border)] bg-transparent hover:border-[var(--hestia-primary)]"}`}
                >
                  {done && <Check className="w-3 h-3" />}
                </button>
                {item.custom && item.itemId ? (
                  <>
                    <EditableText text={item.text} done={done} onSave={v => edit(item.itemId!, v)} />
                    <Button
                      variant="ghost" size="icon"
                      className="h-6 w-6 shrink-0 text-muted-foreground/50 hover:text-destructive opacity-60 group-hover:opacity-100"
                      title={tp.deleteItem}
                      onClick={() => remove(item.itemId!, item.taskId)}
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </Button>
                  </>
                ) : (
                  <span
                    className={`flex-1 text-sm leading-snug cursor-pointer ${done ? "text-muted-foreground line-through" : "text-foreground"}`}
                    onClick={() => toggle(item.taskId)}
                  >
                    {item.text}
                  </span>
                )}
              </li>
            );
          })}
        </ul>

        <div className="flex items-center gap-2 pt-1">
          <Plus className="h-4 w-4 text-muted-foreground shrink-0" />
          <input
            value={newText}
            onChange={e => setNewText(e.target.value)}
            onKeyDown={e => { if (e.key === "Enter") { e.preventDefault(); add(); } }}
            placeholder={tp.newItemPlaceholder}
            aria-label={tp.newItemLabel}
            className="flex-1 text-sm bg-transparent border-b border-border focus:border-primary/60 focus:outline-none py-1"
          />
          <Button size="sm" variant="outline" onClick={add} disabled={!newText.trim()}>
            {tp.addItem}
          </Button>
        </div>
      </CardContent>
    </Card>
  );
}
