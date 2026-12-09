import { Card, CardHeader, CardTitle, CardContent, CardDescription } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ArrowRight, Pencil } from "lucide-react";
import { WorkshopInput, TemplateInfo } from "@/lib/workshop-generator";
import { TemplateUploadBox } from "./TemplateUploadBox";

interface Props {
  settings: Partial<WorkshopInput>;
  /** The course's slide template, shown read-only; null means the default design */
  courseTemplate?: TemplateInfo | null;
  onEdit: () => void;
  onContinue: () => void;
  onTitleChange?: (title: string) => void;
  isLoading?: boolean;
}

export default function CourseSummary({ settings, onEdit, onContinue, onTitleChange, isLoading = false, courseTemplate }: Props) {
  return (
    <div className="space-y-4">
      <Card className="border-border/60 shadow-lg">
        <CardHeader>
          <CardTitle className="font-display text-2xl">Überblick</CardTitle>
          <CardDescription>
            Die Sitzung übernimmt diese Einstellungen aus dem Kurs. Du kannst sie für diese Sitzung anpassen.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-6">
          {/* Session title */}
          <div className="space-y-1.5">
            <Label htmlFor="session-title" className="font-body font-medium">
              Name der Sitzung
            </Label>
            <Input
              id="session-title"
              placeholder="z. B. Einführung in die Rekursion"
              value={settings.title ?? ""}
              onChange={(e) => onTitleChange?.(e.target.value)}
              disabled={isLoading}
              className="text-sm"
            />
          </div>
          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="text-sm font-semibold text-muted-foreground font-body">Art</p>
              <p className="font-medium text-foreground">{settings.sessionType === "other" ? settings.sessionTypeOther : settings.sessionType}</p>
            </div>
            <div>
              <p className="text-sm font-semibold text-muted-foreground font-body">Dauer</p>
              <p className="font-medium text-foreground">{settings.duration} min</p>
            </div>
            <div className="col-span-2">
              <p className="text-sm font-semibold text-muted-foreground font-body">Aktivitäten</p>
              <div className="flex flex-wrap gap-1 mt-1">
                {settings.selectedActivities?.length ? settings.selectedActivities.map(a => (
                  <Badge key={a} variant="secondary">{a}</Badge>
                )) : <span className="text-sm text-muted-foreground">Keine angegeben</span>}
              </div>
            </div>
            <div className="col-span-2">
              <p className="text-sm font-semibold text-muted-foreground font-body">Materialien</p>
              <div className="flex flex-wrap gap-1 mt-1">
                {settings.availableMaterials?.length ? settings.availableMaterials.map(m => (
                  <Badge key={m} variant="outline">{m}</Badge>
                )) : <span className="text-sm text-muted-foreground">Keine angegeben</span>}
              </div>
            </div>

            <div className="col-span-2 pt-4 border-t border-border/50">
              <p className="text-sm font-semibold text-muted-foreground font-body mb-2">Folienvorlage</p>
              <div className="w-[220px]">
                <TemplateUploadBox
                  fileName={courseTemplate ? courseTemplate.name || "Kursvorlage" : null}
                  caption="Aus dem Kurs"
                  emptyHint="Standarddesign"
                  note="Lässt sich später noch ändern."
                />
              </div>
            </div>
          </div>
          <div className="flex justify-between pt-4 border-t border-border/50">
            <Button type="button" variant="outline" onClick={onEdit} disabled={isLoading} className="gap-2">
              <Pencil className="h-4 w-4" /> Einstellungen ändern
            </Button>
            <Button onClick={onContinue} size="lg" disabled={isLoading} className="gap-2">
              Weiter zu den Lernzielen <ArrowRight className="h-4 w-4" />
            </Button>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
