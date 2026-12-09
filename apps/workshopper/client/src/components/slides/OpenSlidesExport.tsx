import { saveAs } from "file-saver";
import { Download, FileJson, FileSpreadsheet } from "lucide-react";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { toast } from "@/hooks/use-toast";
import type { LearningGoalPlan, WorkshopInput, WorkshopSession } from "@/lib/workshop-generator";
import { buildSessionExport, exportFileName, toOpenSlidesCsv } from "@/lib/openslides-export";
import { useI18n } from "@/hooks/use-language";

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
  const { t } = useI18n();
  const to = t.timetable.openSlides;
  const data = () => buildSessionExport(session, meta, goals);

  const downloadCsv = () => {
    // The BOM lets spreadsheet programs read the umlauts as UTF-8
    const blob = new Blob(["﻿" + toOpenSlidesCsv(data())], { type: "text/csv;charset=utf-8" });
    saveAs(blob, exportFileName(session.title, "csv"));
    toast({ title: to.csvDownloaded, description: to.csvDownloadedHint });
  };

  const downloadJson = () => {
    const blob = new Blob([JSON.stringify(data(), null, 2)], { type: "application/json;charset=utf-8" });
    saveAs(blob, exportFileName(session.title, "json"));
    toast({ title: to.jsonDownloaded });
  };

  const total = session.blocks.reduce((s, b) => s + (b.duration || 0), 0);

  return (
    <Card className="border-border/60 shadow-sm">
      <CardHeader>
        <CardTitle className="font-display text-xl">{to.title}</CardTitle>
        <CardDescription>
          {to.description(session.blocks.length, total)}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        <div className="flex flex-wrap gap-2">
          <Button onClick={downloadCsv} className="gap-2">
            <FileSpreadsheet className="h-4 w-4" /> {to.csvButton} <Download className="h-3.5 w-3.5 opacity-70" />
          </Button>
          <Button variant="outline" onClick={downloadJson} className="gap-2">
            <FileJson className="h-4 w-4" /> {to.jsonButton} <Download className="h-3.5 w-3.5 opacity-70" />
          </Button>
        </div>

        <div className="rounded-lg border border-border/60 bg-muted/30 p-4 text-sm font-body leading-relaxed space-y-2">
          <p className="font-semibold">{to.guideTitle}</p>
          <ol className="list-decimal pl-5 space-y-1">
            <li>{to.step1[0]}<strong>CSV</strong>{to.step1[1]}</li>
            <li>{to.step2[0]}<strong>{to.agenda}</strong>{to.step2[1]}</li>
            <li>{to.step3[0]}<strong>{to.import}</strong>{to.step3[1]}</li>
            <li>{to.step4}</li>
            <li>{to.step5}</li>
          </ol>
          <p className="text-muted-foreground text-xs">
            {to.columnsNote}
          </p>
        </div>
      </CardContent>
    </Card>
  );
}
