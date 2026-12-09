import { useState, useEffect, useRef } from "react";
import { useI18n } from "@/hooks/use-language";

/**
 * One text of a block (a step, a prompt, the objective). Double-click turns it into a text field;
 * in edit mode it always is one. Enter or leaving the field saves, Shift+Enter adds a line break,
 * Escape cancels. The pencil of the block (edit mode) is an optional way to open all fields at once.
 */
export function InlineEditableStep({
  text,
  cleanText,
  isEditMode,
  onSave,
  className,
  style
}: {
  text: string;
  cleanText: string;
  isEditMode: boolean;
  onSave: (newText: string) => void;
  className?: string;
  style?: React.CSSProperties;
}) {
  const { t } = useI18n();
  const [val, setVal] = useState(cleanText);
  const [isEditing, setIsEditing] = useState(false);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  /** Set by Escape, so the blur that follows doesn't save */
  const cancelledRef = useRef(false);

  useEffect(() => {
    setVal(cleanText);
  }, [cleanText]);

  const showField = isEditMode || isEditing;

  // Grow the textarea with its content so long prompts are never cut off
  useEffect(() => {
    const el = textareaRef.current;
    if (!el) return;
    el.style.height = "auto";
    el.style.height = `${el.scrollHeight}px`;
  }, [val, showField]);

  // A field opened by double-click gets the focus, with the cursor at the end
  useEffect(() => {
    if (!isEditing) return;
    const el = textareaRef.current;
    if (!el) return;
    el.focus();
    el.setSelectionRange(el.value.length, el.value.length);
  }, [isEditing]);

  const save = () => {
    if (val === cleanText) return;
    // Put the edited text back in place of the shown part, keeping prefixes like "5 min - Prompt: "
    if (cleanText && text.includes(cleanText)) {
      onSave(text.replace(cleanText, val));
    } else if (!cleanText && text) {
      // Empty step with only a prefix (e.g. "5 min - Prompt: "): keep the prefix, append the new text
      onSave(text + val);
    } else {
      onSave(val);
    }
  };

  const handleBlur = () => {
    if (cancelledRef.current) {
      cancelledRef.current = false;
      setVal(cleanText);
    } else {
      save();
    }
    setIsEditing(false);
  };

  if (showField) {
    return (
      <textarea rows={1}
        ref={textareaRef}
        value={val}
        onChange={e => setVal(e.target.value)}
        onBlur={handleBlur}
        onClick={e => e.stopPropagation()}
        onPointerDown={e => e.stopPropagation()}
        placeholder={t.timetable.inline.enterText}
        title={t.timetable.inline.enterSavesShiftEnter}
        onKeyDown={e => {
          if (e.key === "Enter" && !e.shiftKey) {
            e.preventDefault();
            e.currentTarget.blur();
          } else if (e.key === "Escape") {
            e.preventDefault();
            e.stopPropagation();
            cancelledRef.current = true;
            e.currentTarget.blur();
          }
        }}
        className={`w-full bg-transparent border border-primary/30 rounded focus:border-primary focus:ring-1 focus:ring-primary focus:outline-none resize-none overflow-hidden ${className || ""}`}
        style={style}
      />
    );
  }

  return (
    <div
      className={`cursor-text rounded hover:bg-primary/5 whitespace-pre-wrap ${className || ""}`}
      style={style}
      title={t.timetable.inline.doubleClickToEdit}
      onDoubleClick={e => { e.stopPropagation(); setIsEditing(true); }}
    >
      {cleanText || <span className="text-muted-foreground not-italic">{t.timetable.inline.doubleClickToFill}</span>}
    </div>
  );
}
