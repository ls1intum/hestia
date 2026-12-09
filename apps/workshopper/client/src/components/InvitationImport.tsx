import { useState } from "react";
import { Mail, Loader2, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { parseInvitation, handleAuthError, errorMessage } from "@/lib/api";
import type { InvitationDetails } from "@/lib/workshop-generator";
import { toast } from "@/hooks/use-toast";

/** Longest invitation the server reads (it cuts longer text). */
const MAX_INVITATION_CHARS = 20_000;

interface Props {
  /** Fills the form with what the invitation states; returns the labels of the fields it changed. */
  onApply: (details: InvitationDetails) => string[];
  disabled?: boolean;
}

/** "Einladung einfügen": the lecturer pastes an invitation e-mail and the AI fills in the form. */
export function InvitationImport({ onApply, disabled }: Props) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [loading, setLoading] = useState(false);

  const read = async () => {
    if (!text.trim() || loading) return;
    setLoading(true);
    try {
      const details = await parseInvitation(text.slice(0, MAX_INVITATION_CHARS));
      const filled = onApply(details);
      if (filled.length === 0) {
        toast({ title: "Nichts gefunden", description: "Die Einladung enthält keine Angaben, die das Formular braucht." });
        return;
      }
      toast({ title: "Einladung übernommen", description: `Ausgefüllt: ${filled.join(", ")}. Bitte prüfe die Werte.` });
      setOpen(false);
      setText("");
    } catch (err) {
      if (!handleAuthError(err)) {
        toast({ title: "Einladung konnte nicht gelesen werden", description: errorMessage(err, "Bitte versuch es noch einmal."), variant: "destructive" });
      }
    } finally {
      setLoading(false);
    }
  };

  if (!open) {
    return (
      <Button type="button" variant="outline" size="sm" className="gap-2" onClick={() => setOpen(true)} disabled={disabled}>
        <Mail className="h-4 w-4" /> Einladung einfügen
      </Button>
    );
  }

  return (
    <div className="space-y-2 rounded-lg border border-primary/30 bg-primary/5 p-3">
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm font-medium font-body">Einladung einfügen</p>
        <Button type="button" variant="ghost" size="icon" className="h-7 w-7" onClick={() => setOpen(false)} disabled={loading} title="Schließen">
          <X className="h-4 w-4" />
        </Button>
      </div>
      <p className="text-xs text-muted-foreground font-body">
        Füg die Einladungs-Mail ein. Die KI übernimmt Titel, Termin, Uhrzeit, Teilnehmende und Zielgruppe; was fehlt, bleibt, wie es ist.
      </p>
      <Textarea
        value={text}
        onChange={(e) => setText(e.target.value)}
        placeholder="Hier die Einladung einfügen…"
        rows={6}
        maxLength={MAX_INVITATION_CHARS}
        disabled={loading}
        className="font-body text-sm bg-background"
      />
      <div className="flex justify-end">
        <Button type="button" size="sm" className="gap-2" onClick={read} disabled={loading || !text.trim()}>
          {loading ? <><Loader2 className="h-4 w-4 animate-spin" /> Lese Einladung…</> : "Felder ausfüllen"}
        </Button>
      </div>
    </div>
  );
}
