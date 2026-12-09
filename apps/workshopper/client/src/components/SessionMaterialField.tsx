import { useRef, useState } from "react";
import { FileUp, Loader2, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { MAX_MATERIAL_CHARS } from "@/lib/workshop-generator";
import { readMaterialPdf, handleAuthError, errorMessage } from "@/lib/api";
import { toast } from "@/hooks/use-toast";

interface Props {
  value: string;
  onChange: (value: string) => void;
  disabled?: boolean;
}

const TEXT_FILE = /\.(txt|md|markdown)$/i;
const PDF_FILE = /\.pdf$/i;

/** Joins existing and added material, cut to the limit. */
function append(current: string, added: string): { text: string; cut: boolean } {
  const joined = current.trim() ? `${current.trimEnd()}\n\n${added.trim()}` : added.trim();
  return { text: joined.slice(0, MAX_MATERIAL_CHARS), cut: joined.length > MAX_MATERIAL_CHARS };
}

/**
 * "Eigenes Material": text the session should revolve around (a taxonomy, a workflow, a script),
 * pasted or read from a .txt/.md file (in the browser) or a PDF (text read by the server, not stored).
 */
export function SessionMaterialField({ value, onChange, disabled }: Props) {
  const fileInput = useRef<HTMLInputElement>(null);
  const [reading, setReading] = useState(false);

  const addFile = async (file: File) => {
    setReading(true);
    try {
      let text: string;
      if (TEXT_FILE.test(file.name) || file.type.startsWith("text/")) {
        text = await file.text();
      } else if (PDF_FILE.test(file.name) || file.type === "application/pdf") {
        text = await readMaterialPdf(file);
      } else {
        toast({ title: "Dateityp nicht unterstützt", description: "Lade eine .txt-, .md- oder .pdf-Datei hoch.", variant: "destructive" });
        return;
      }
      if (!text.trim()) {
        toast({ title: "Kein Text gefunden", description: `${file.name} enthält keinen lesbaren Text.`, variant: "destructive" });
        return;
      }
      const { text: next, cut } = append(value, text);
      onChange(next);
      if (cut) {
        toast({ title: "Material gekürzt", description: `Es werden höchstens ${MAX_MATERIAL_CHARS.toLocaleString("de-DE")} Zeichen verwendet.` });
      }
    } catch (err) {
      if (!handleAuthError(err)) {
        toast({ title: "Datei konnte nicht gelesen werden", description: errorMessage(err, "Bitte versuch es noch einmal."), variant: "destructive" });
      }
    } finally {
      setReading(false);
      if (fileInput.current) fileInput.current.value = "";
    }
  };

  return (
    <div className="space-y-2">
      <div className="flex items-end justify-between gap-2">
        <Label htmlFor="material" className="font-body font-medium">
          Eigenes Material <span className="text-muted-foreground font-normal">(optional)</span>
        </Label>
        <div className="flex items-center gap-1">
          {value && (
            <Button type="button" variant="ghost" size="sm" className="h-7 gap-1 text-xs text-muted-foreground" onClick={() => onChange("")} disabled={disabled || reading}>
              <X className="h-3 w-3" /> Leeren
            </Button>
          )}
          <Button type="button" variant="outline" size="sm" className="h-7 gap-1.5 text-xs" onClick={() => fileInput.current?.click()} disabled={disabled || reading}>
            {reading ? <Loader2 className="h-3 w-3 animate-spin" /> : <FileUp className="h-3 w-3" />}
            Datei hochladen
          </Button>
          <input
            ref={fileInput}
            type="file"
            accept=".txt,.md,.markdown,.pdf,text/plain,text/markdown,application/pdf"
            className="hidden"
            onChange={(e) => { const f = e.target.files?.[0]; if (f) void addFile(f); }}
          />
        </div>
      </div>
      <p className="text-xs text-muted-foreground font-body">
        Text, um den sich die Sitzung drehen soll, z.B. eine Taxonomie oder ein Workflow. Einfügen oder als .txt, .md oder .pdf hochladen.
      </p>
      <Textarea
        id="material"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder="Material hier einfügen…"
        rows={4}
        maxLength={MAX_MATERIAL_CHARS}
        disabled={disabled || reading}
        className="font-body text-sm"
      />
      {value.length > 0 && (
        <p className="text-xs text-muted-foreground font-body text-right">
          {value.length.toLocaleString("de-DE")} / {MAX_MATERIAL_CHARS.toLocaleString("de-DE")} Zeichen
        </p>
      )}
    </div>
  );
}
