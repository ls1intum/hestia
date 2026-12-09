import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from "@/components/ui/card";
import { ArrowLeft, Check, Loader2 } from "lucide-react";
import { TemplateInfo } from "@/lib/workshop-generator";
import { uploadCourseTemplate, deleteCourseTemplate } from "@/lib/api";
import { toast } from "@/hooks/use-toast";
import { TemplateUploadBox } from "./TemplateUploadBox";
import { useI18n } from "@/hooks/use-language";

interface Props {
  /** The saved course; null until step 1 has been saved */
  courseId: string | null;
  template: TemplateInfo | null;
  onTemplateChange: (info: TemplateInfo | null) => void;
  onBack: () => void;
  onFinish: () => void;
  isLoading?: boolean;
}

/** Last step of creating or editing a course: its slide template, used by all of its sessions. */
export default function CourseTemplateStep({ courseId, template, onTemplateChange, onBack, onFinish, isLoading = false }: Props) {
  const [busy, setBusy] = useState(false);
  const { t: tr } = useI18n();
  const t = tr.dashboard.courseTemplate;

  const upload = async (file: File) => {
    if (!courseId) return;
    setBusy(true);
    try {
      await uploadCourseTemplate(courseId, file);
      onTemplateChange({ source: "COURSE", name: file.name });
      toast({ title: t.saved, description: t.savedText });
    } catch (err) {
      toast({ title: t.uploadFailed, description: err instanceof Error ? err.message : tr.common.error, variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    if (!courseId) return;
    setBusy(true);
    try {
      await deleteCourseTemplate(courseId);
      onTemplateChange(null);
      toast({ title: t.removed, description: t.removedText });
    } catch {
      toast({ title: t.removeFailed, variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-2">
      <Card className="border-border/60 shadow-lg">
        <CardHeader>
          <CardTitle className="font-display text-3xl">{t.title}</CardTitle>
          <CardDescription>
            {t.description}
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-6">
          <div className="w-[220px]">
            <TemplateUploadBox
              fileName={template ? template.name || t.courseTemplate : null}
              caption={t.replace}
              isBusy={busy}
              onUpload={courseId ? upload : undefined}
              onRemove={remove}
              removeTitle={t.removeTitle}
              note={courseId ? undefined : t.availableLater}
            />
          </div>

          <div className="flex justify-between pt-2">
            <Button type="button" variant="outline" onClick={onBack} disabled={isLoading || busy} className="gap-2 font-body">
              <ArrowLeft className="h-4 w-4" /> {tr.common.back}
            </Button>
            <Button
              type="button"
              size="lg"
              onClick={onFinish}
              disabled={isLoading || busy}
              className="px-10 font-body font-semibold text-base gap-2"
            >
              {isLoading ? <><Loader2 className="h-5 w-5 animate-spin" /> {t.saving}</> : <>{t.save} <Check className="h-4 w-4" /></>}
            </Button>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
