import { saveAs } from "file-saver";
import { Download, FileJson, FileSpreadsheet } from "lucide-react";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { toast } from "@/hooks/use-toast";
import type { LearningGoalPlan, WorkshopInput, WorkshopSession } from "@/lib/workshop-generator";
import { buildSessionExport, exportFileName, toOpenSlidesCsv } from "@/lib/openslides-export";

/**
 * Preparation step: the session as a file for OpenSlides. The CSV is OpenSlides' agenda import
 * (one topic per block); the JSON holds everything (times, goal, steps, materials) for other uses.
 * Both are built in the browser from the timetable.
 */
export function OpenSlidesExport({ session, meta, goals }: {
  session: WorkshopSession;
  meta: Partial<WorkshopInput>;
  goals: LearningGoalPlan[];
}) {
  const data = () => buildSessionExport(session, meta, goals);

  const downloadCsv = () => {
    // The BOM lets spreadsheet programs read the umlauts as UTF-8
    const blob = new Blob(["﻿" + toOpenSlidesCsv(data())], { type: "text/csv;charset=utf-8" });
    saveAs(blob, exportFileName(session.title, "csv"));
    toast({ title: "CSV heruntergeladen", description: "Importiere sie in OpenSlides unter Tagesordnung → Importieren." });
  };

  const downloadJson = () => {
    const blob = new Blob([JSON.stringify(data(), null, 2)], { type: "application/json;charset=utf-8" });
    saveAs(blob, exportFileName(session.title, "json"));
    toast({ title: "JSON heruntergeladen" });
  };

  const total = session.blocks.reduce((s, b) => s + (b.duration || 0), 0);

  return (
    <Card className="border-border/60 shadow-sm">
      <CardHeader>
        <CardTitle className="font-display text-xl">Für OpenSlides exportieren</CardTitle>
        <CardDescription>
          Dein Ablauf ({session.blocks.length} Blöcke, {total} min) als Datei für OpenSlides: jeder Block wird ein
          Tagesordnungspunkt mit Zeit, Lernziel, deinen Schritten, den Schritten der Teilnehmenden und dem Material.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        <div className="flex flex-wrap gap-2">
          <Button onClick={downloadCsv} className="gap-2">
            <FileSpreadsheet className="h-4 w-4" /> Tagesordnung als CSV <Download className="h-3.5 w-3.5 opacity-70" />
          </Button>
          <Button variant="outline" onClick={downloadJson} className="gap-2">
            <FileJson className="h-4 w-4" /> Alles als JSON <Download className="h-3.5 w-3.5 opacity-70" />
          </Button>
        </div>

        <div className="rounded-lg border border-border/60 bg-muted/30 p-4 text-sm font-body leading-relaxed space-y-2">
          <p className="font-semibold">So kommt der Ablauf in OpenSlides</p>
          <ol className="list-decimal pl-5 space-y-1">
            <li>Lade die <strong>CSV</strong> herunter.</li>
            <li>Öffne in OpenSlides deine Veranstaltung und geh zu <strong>Tagesordnung</strong>.</li>
            <li>Wähle im Menü (⋮) <strong>Importieren</strong> und lade die CSV hoch. Prüf in der Vorschau, dass Komma als Trennzeichen und UTF-8 eingestellt sind.</li>
            <li>Importiere. Jeder Block ist jetzt ein Thema mit Dauer; Zeiten, Lernziel und Schritte stehen im Text, die Uhrzeit im Kommentar. Pausen und Puffer sind „intern“ und nur für dich sichtbar.</li>
            <li>Ergänze in OpenSlides deine Folien oder Dateien an den Themen und projiziere sie in der Sitzung.</li>
          </ol>
          <p className="text-muted-foreground text-xs">
            Die Spalten folgen der Tagesordnungs-Importvorlage von OpenSlides 4 (title, text, agenda_duration,
            agenda_comment, agenda_type). Weicht deine OpenSlides-Version ab, lade dort die Beispieldatei des Imports
            herunter und vergleiche die Spalten. Die JSON enthält alle Angaben, falls du sie anders weiterverwenden willst.
          </p>
        </div>
      </CardContent>
    </Card>
  );
}
