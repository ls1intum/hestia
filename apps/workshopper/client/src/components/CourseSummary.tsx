import { Card, CardHeader, CardTitle, CardContent, CardDescription } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ArrowRight, Pencil } from "lucide-react";
import { WorkshopInput, TemplateInfo } from "@/lib/workshop-generator";
import { TemplateUploadBox } from "./TemplateUploadBox";
import { useI18n } from "@/hooks/use-language";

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
  const { t: tr } = useI18n();
  const t = tr.dashboard.courseSummary;
  return (
    <div className="space-y-4">
      <Card className="border-border/60 shadow-lg">
        <CardHeader>
          <CardTitle className="font-display text-2xl">{t.title}</CardTitle>
          <CardDescription>
            {t.description}
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-6">
          {/* Session title */}
          <div className="space-y-1.5">
            <Label htmlFor="session-title" className="font-body font-medium">
              {t.sessionName}
            </Label>
            <Input
              id="session-title"
              placeholder={t.sessionPlaceholder}
              value={settings.title ?? ""}
              onChange={(e) => onTitleChange?.(e.target.value)}
              disabled={isLoading}
              className="text-sm"
            />
          </div>
          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="text-sm font-semibold text-muted-foreground font-body">{t.type}</p>
              <p className="font-medium text-foreground">{settings.sessionType === "other" ? settings.sessionTypeOther : (tr.forms.step1.sessionTypes[settings.sessionType as keyof typeof tr.forms.step1.sessionTypes] ?? settings.sessionType)}</p>
            </div>
            <div>
              <p className="text-sm font-semibold text-muted-foreground font-body">{t.duration}</p>
              <p className="font-medium text-foreground">{t.minutes(settings.duration)}</p>
            </div>
            <div className="col-span-2">
              <p className="text-sm font-semibold text-muted-foreground font-body">{t.activities}</p>
              <div className="flex flex-wrap gap-1 mt-1">
                {settings.selectedActivities?.length ? settings.selectedActivities.map(a => (
                  <Badge key={a} variant="secondary">{a}</Badge>
                )) : <span className="text-sm text-muted-foreground">{t.noneGiven}</span>}
              </div>
            </div>
            <div className="col-span-2">
              <p className="text-sm font-semibold text-muted-foreground font-body">{t.materials}</p>
              <div className="flex flex-wrap gap-1 mt-1">
                {settings.availableMaterials?.length ? settings.availableMaterials.map(m => (
                  <Badge key={m} variant="outline">{m}</Badge>
                )) : <span className="text-sm text-muted-foreground">{t.noneGiven}</span>}
              </div>
            </div>

            <div className="col-span-2 pt-4 border-t border-border/50">
              <p className="text-sm font-semibold text-muted-foreground font-body mb-2">{t.slideTemplate}</p>
              <div className="w-[220px]">
                <TemplateUploadBox
                  fileName={courseTemplate ? courseTemplate.name || t.courseTemplate : null}
                  caption={t.fromCourse}
                  emptyHint={t.defaultDesign}
                  note={t.changeLater}
                />
              </div>
            </div>
          </div>
          <div className="flex justify-between pt-4 border-t border-border/50">
            <Button type="button" variant="outline" onClick={onEdit} disabled={isLoading} className="gap-2">
              <Pencil className="h-4 w-4" /> {t.edit}
            </Button>
            <Button onClick={onContinue} size="lg" disabled={isLoading} className="gap-2">
              {t.continue} <ArrowRight className="h-4 w-4" />
            </Button>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
