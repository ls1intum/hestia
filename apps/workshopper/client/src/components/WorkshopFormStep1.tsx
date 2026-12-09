import { useState, useEffect, useRef } from "react";
import { ArrowLeft, ArrowRight } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Input } from "@/components/ui/input";
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from "@/components/ui/card";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { WorkshopInput, SessionType, InvitationDetails, MAX_MATERIAL_CHARS } from "@/lib/workshop-generator";
import { rangeMinutes, addMinutes } from "@/lib/time-range";
import { InvitationImport } from "./InvitationImport";
import { SessionMaterialField } from "./SessionMaterialField";

interface Props {
  onNext: (input: Partial<WorkshopInput>) => void;
  isLoading?: boolean;
  initialInput?: Partial<WorkshopInput>;
  entityType?: "SESSION" | "COURSE";
  /** N-4: when provided, renders a Back button (used when editing course session settings) */
  onBack?: () => void;
  /** Called on every change so the wizard always holds the current values (like the other form steps) */
  onChange?: (input: Partial<WorkshopInput>) => void;
}

const MAX_DURATION = 480;
type DurationMode = "minutes" | "range";

const clampDuration = (n: number) => Math.max(0, Math.min(MAX_DURATION, n));

export default function WorkshopFormStep1({ onNext, isLoading = false, initialInput, entityType = "SESSION", onBack, onChange }: Props) {
  const isSession = entityType === "SESSION";
  const [title, setTitle] = useState(initialInput?.title ?? "");
  const [duration, setDuration] = useState<number | "">(initialInput?.duration ?? 90);
  const [durationMode, setDurationMode] = useState<DurationMode>(
    initialInput?.startTime && initialInput?.endTime ? "range" : "minutes");
  const [startTime, setStartTime] = useState(initialInput?.startTime ?? "");
  const [endTime, setEndTime] = useState(initialInput?.endTime ?? "");
  const [date, setDate] = useState(initialInput?.date ?? "");
  const [location, setLocation] = useState(initialInput?.location ?? "");
  const [participants, setParticipants] = useState<number | "">(initialInput?.participants ?? 50);
  const [sessionType, setSessionType] = useState<SessionType>((initialInput?.sessionType as SessionType) ?? "lecture");
  const [sessionTypeOther, setSessionTypeOther] = useState(initialInput?.sessionTypeOther ?? "");
  const [studentBackground, setStudentBackground] = useState(initialInput?.studentBackground ?? "");
  const [material, setMaterial] = useState(initialInput?.material ?? "");

  useEffect(() => {
    if (initialInput?.title !== undefined) {
      setTitle(initialInput.title);
    }
  }, [initialInput?.title]);

  /** Minutes of the time range, or null while it is incomplete or the end is not after the start. */
  const rangeDuration = durationMode === "range" ? rangeMinutes(startTime, endTime) : null;
  const effectiveDuration = durationMode === "range" ? (rangeDuration ?? 0) : Number(duration) || 0;

  /** The form's values; while typing (raw) the title isn't trimmed, so a trailing space survives the sync. */
  const currentValues = (raw = false): Partial<WorkshopInput> => ({
    title: (raw ? title : title.trim()) || undefined,
    duration: clampDuration(effectiveDuration),
    startTime: durationMode === "range" && startTime ? startTime : undefined,
    endTime: durationMode === "range" && endTime ? endTime : undefined,
    date: isSession && date ? date : undefined,
    location: isSession ? (raw ? location : location.trim()) || undefined : undefined,
    participants: Math.max(0, Math.min(500, Number(participants) || 0)),
    sessionType,
    sessionTypeOther: sessionType === "other" ? sessionTypeOther.trim() || undefined : undefined,
    studentBackground: studentBackground.trim() || undefined,
    material: isSession && material.trim() ? material.slice(0, MAX_MATERIAL_CHARS) : undefined,
  });

  // Keep the wizard in sync while typing (skipping the first render, which only shows saved values)
  const mounted = useRef(false);
  useEffect(() => {
    if (!mounted.current) { mounted.current = true; return; }
    onChange?.(currentValues(true));
  }, [title, duration, durationMode, startTime, endTime, date, location, participants, sessionType, sessionTypeOther, studentBackground, material]); // eslint-disable-line react-hooks/exhaustive-deps

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const values = currentValues();
    setDuration(values.duration ?? 0);
    setParticipants(values.participants ?? 0);
    onNext(values);
  };

  const switchMode = (mode: DurationMode) => {
    if (mode === durationMode) return;
    if (mode === "minutes" && rangeDuration) setDuration(clampDuration(rangeDuration));
    if (mode === "range" && startTime && !endTime && Number(duration) > 0) {
      setEndTime(addMinutes(startTime, Number(duration)) ?? "");
    }
    setDurationMode(mode);
  };

  /** Fills in what the invitation states; fields it doesn't mention keep their value. */
  const applyInvitation = (d: InvitationDetails): string[] => {
    const filled: string[] = [];
    if (d.title) { setTitle(d.title.slice(0, 200)); filled.push("Titel"); }
    if (d.sessionType) { setSessionType(d.sessionType); filled.push("Art"); }
    if (d.startTime && (d.endTime || d.duration)) {
      const end = d.endTime ?? addMinutes(d.startTime, d.duration ?? 0);
      if (end) {
        setStartTime(d.startTime);
        setEndTime(end);
        setDurationMode("range");
        filled.push("Uhrzeit");
      } else if (d.duration) {
        setDuration(clampDuration(d.duration));
        setDurationMode("minutes");
        filled.push("Dauer");
      }
    } else if (d.duration) {
      setDuration(clampDuration(d.duration));
      setDurationMode("minutes");
      filled.push("Dauer");
    } else if (d.startTime) {
      setStartTime(d.startTime);
    }
    if (d.participants) { setParticipants(Math.min(500, d.participants)); filled.push("Teilnehmende"); }
    if (d.studentBackground) { setStudentBackground(d.studentBackground.slice(0, 200)); filled.push("Zielgruppe"); }
    if (isSession && d.date) { setDate(d.date); filled.push("Datum"); }
    if (isSession && d.location) { setLocation(d.location.slice(0, 200)); filled.push("Ort"); }
    // Details of the topic help the generation; added as own material unless there is some already
    if (isSession && d.notes && !material.trim()) { setMaterial(d.notes.slice(0, MAX_MATERIAL_CHARS)); filled.push("Material (Details aus der Einladung)"); }
    return filled;
  };

  // I-1: require at least 10 minutes so the AI can produce a meaningful timetable
  const canSubmit = !isLoading && effectiveDuration >= 10 && (entityType !== "COURSE" || title.trim() !== "");
  const rangeIncomplete = durationMode === "range" && (!startTime || !endTime);
  const rangeInvalid = durationMode === "range" && !!startTime && !!endTime && rangeDuration === null;

  return (
    <Card className="border-border/60 shadow-lg">
      <CardHeader>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1.5">
            <CardTitle className="font-display text-3xl">
              {entityType === "COURSE" ? "Kurs einrichten" : "Sitzung einrichten"}
            </CardTitle>
            <CardDescription>
              Die Eckdaten für {entityType === "COURSE" ? "deinen Kurs" : "deine Sitzung"}.
            </CardDescription>
          </div>
          {isSession && <InvitationImport onApply={applyInvitation} disabled={isLoading} />}
        </div>
      </CardHeader>
      <CardContent>
        <form onSubmit={handleSubmit} className="space-y-6">
          {/* Title — required for courses, optional for sessions */}
          <div className="space-y-2">
            <Label htmlFor="title" className="font-body font-medium">
              {entityType === "COURSE" ? "Kurstitel" : "Titel der Sitzung"}
              {isSession && <span className="text-muted-foreground font-normal"> (optional)</span>}
            </Label>
            <Input
              id="title"
              placeholder={entityType === "COURSE" ? "z.B. Einführung in Machine Learning" : "z.B. Woche 3 – Regressionsanalyse"}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              disabled={isLoading}
              required={entityType === "COURSE"}
              maxLength={200}
            />
          </div>

          {/* Session Type */}
          <div className="space-y-2">
            <Label htmlFor="sessionType" className="font-body font-medium">Art der Sitzung</Label>
            <Select value={sessionType} onValueChange={(v) => setSessionType(v as SessionType)} disabled={isLoading}>
              <SelectTrigger id="sessionType">
                <SelectValue placeholder="Art wählen" />
              </SelectTrigger>
              <SelectContent>
                <SelectItem value="lecture">Vorlesung</SelectItem>
                <SelectItem value="workshop">Workshop</SelectItem>
                <SelectItem value="exercise">Übung</SelectItem>
                <SelectItem value="seminar">Seminar</SelectItem>
                <SelectItem value="practical">Praktikum</SelectItem>
                <SelectItem value="other">Andere…</SelectItem>
              </SelectContent>
            </Select>
            {sessionType === "other" && (
              <Input
                placeholder="Welche Art?"
                value={sessionTypeOther}
                onChange={(e) => setSessionTypeOther(e.target.value)}
                maxLength={100}
                disabled={isLoading}
                className="mt-2"
              />
            )}
          </div>

          {/* Date and location (sessions only; for the lecturer, not used by the generation) */}
          {isSession && (
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div className="space-y-2">
                <Label htmlFor="date" className="font-body font-medium">
                  Datum <span className="text-muted-foreground font-normal">(optional)</span>
                </Label>
                <Input id="date" type="date" value={date} onChange={(e) => setDate(e.target.value)} disabled={isLoading} />
              </div>
              <div className="space-y-2">
                <Label htmlFor="location" className="font-body font-medium">
                  Ort <span className="text-muted-foreground font-normal">(optional)</span>
                </Label>
                <Input id="location" placeholder="z.B. Raum 0.001 oder Zoom" value={location} onChange={(e) => setLocation(e.target.value)} maxLength={200} disabled={isLoading} />
              </div>
            </div>
          )}

          {/* Duration: minutes or a time range */}
          <div className="space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <Label htmlFor={durationMode === "range" ? "startTime" : "duration"} className="font-body font-medium">
                {durationMode === "range" ? "Uhrzeit" : "Dauer (Minuten)"}
              </Label>
              <div className="inline-flex rounded-md border border-border/60 p-0.5 text-xs" role="group" aria-label="Dauer angeben als">
                {([["minutes", "Dauer"], ["range", "Von – bis"]] as const).map(([mode, label]) => (
                  <button
                    key={mode}
                    type="button"
                    onClick={() => switchMode(mode)}
                    disabled={isLoading}
                    aria-pressed={durationMode === mode}
                    className={`rounded px-2.5 py-1 font-body transition-colors ${durationMode === mode ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>
            {durationMode === "minutes" ? (
              <Input
                id="duration"
                type="number"
                min={0}
                max={MAX_DURATION}
                step={5}
                value={duration}
                onChange={(e) => setDuration(e.target.value === "" ? "" : Number(e.target.value))}
                onBlur={(e) => {
                  const n = Number(e.target.value);
                  setDuration(!e.target.value || isNaN(n) ? 0 : clampDuration(n));
                }}
                required
                disabled={isLoading}
                className="no-spinner"
              />
            ) : (
              <div className="flex items-center gap-2">
                <Input id="startTime" type="time" value={startTime} onChange={(e) => setStartTime(e.target.value)} required disabled={isLoading} aria-label="Beginn" />
                <span className="text-muted-foreground">–</span>
                <Input id="endTime" type="time" value={endTime} onChange={(e) => setEndTime(e.target.value)} required disabled={isLoading} aria-label="Ende" />
                <span className="text-sm text-muted-foreground font-body whitespace-nowrap min-w-[5.5rem] text-right">
                  {rangeDuration !== null ? `= ${rangeDuration} Min.` : ""}
                </span>
              </div>
            )}
            {rangeInvalid && <p className="text-xs text-destructive font-body">Das Ende muss nach dem Beginn liegen.</p>}
            {rangeIncomplete && <p className="text-xs text-muted-foreground font-body">Gib Beginn und Ende an, die Dauer wird daraus berechnet.</p>}
            {effectiveDuration > MAX_DURATION && (
              <p className="text-xs text-destructive font-body">Höchstens {MAX_DURATION} Minuten (8 Stunden); geplant werden {MAX_DURATION} Minuten.</p>
            )}
          </div>

          {/* Participants */}
          <div className="space-y-2">
            <Label htmlFor="participants" className="font-body font-medium">Teilnehmende</Label>
            <Input
              id="participants"
              type="number"
              min={0}
              max={500}
              step={1}
              value={participants}
              onChange={(e) => setParticipants(e.target.value === "" ? "" : Number(e.target.value))}
              onBlur={(e) => {
                const n = Number(e.target.value);
                setParticipants(!e.target.value || isNaN(n) ? 0 : Math.max(0, Math.min(500, n)));
              }}
              required
              disabled={isLoading}
              className="no-spinner"
            />
          </div>

          {/* Student Background */}
          <div className="space-y-2">
            <Label htmlFor="background" className="font-body font-medium">
              Zielgruppe / Vorwissen <span className="text-muted-foreground font-normal">(optional)</span>
            </Label>
            <Input
              id="background"
              placeholder="z.B. Bachelor 3. Semester, Master, gemischt, Berufstätige…"
              value={studentBackground}
              onChange={(e) => setStudentBackground(e.target.value)}
              maxLength={200}
              disabled={isLoading}
            />
          </div>

          {/* Own material the session should revolve around (sent to the generation) */}
          {isSession && <SessionMaterialField value={material} onChange={setMaterial} disabled={isLoading} />}

          {/* I-1: show hint when duration is too short */}
          {effectiveDuration > 0 && effectiveDuration < 10 && (
            <p className="text-xs text-destructive font-body">Mindestens 10 Minuten.</p>
          )}

          <div className="flex justify-between pt-2">
            {/* N-4: back button when in course-session editing mode */}
            {onBack ? (
              <Button type="button" variant="outline" onClick={onBack} disabled={isLoading} className="gap-2 font-body">
                <ArrowLeft className="h-4 w-4" /> Zurück
              </Button>
            ) : <div />}
            <Button type="submit" size="lg" className="px-10 font-body font-semibold text-base gap-2" disabled={!canSubmit}>
              Weiter <ArrowRight className="h-4 w-4" />
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
