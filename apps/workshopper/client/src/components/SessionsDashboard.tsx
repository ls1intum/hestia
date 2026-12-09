import { useEffect, useState } from "react";
import { getSessionStatus } from "@/lib/utils";
import {
  GraduationCap,
  BookOpen,
  Clock,
  Loader2,
  Plus,
  Trash2,
  FileText,
  ChevronRight,
  CheckCircle2,
  FileEdit,
  MoreVertical,
  Pencil,
  Presentation,
  ChevronDown,
  Sparkles,
  FolderInput,
} from "lucide-react";
import hestiaLogoLight from "@/assets/logos/wordmark-light.svg";
import hestiaLogoDark from "@/assets/logos/wordmark-dark.svg";
import { Button } from "@/components/ui/button";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogFooter } from "@/components/ui/dialog";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Input } from "@/components/ui/input";
import {
  listSessions,
  deleteSession,
  renameSession,
  downloadPdf,
  downloadPptx,
  moveSessionToCourse,
  downloadCourseZip,
  reorderSessions,
  handleAuthError,
  listCourses,
  deleteCourse,
  renameCourse,
  listReviews,
} from "@/lib/api";
import type { SessionSummary } from "@/lib/workshop-generator";
import { useToast } from "@/hooks/use-toast";
import { ReviewListDialog } from "@/components/ReviewListDialog";
import { MoveSessionDialog, courseLabel } from "@/components/MoveSessionDialog";
import { QuickCreateDialog, type QuickCreateTarget } from "@/components/QuickCreateDialog";

interface Props {
  /** Creates a session (and, with `newCourseTitle`, its new course first) and opens it in the wizard. */
  onQuickCreate: (opts: { sessionTitle: string; courseId?: string | null; newCourseTitle?: string }) => Promise<void>;
  onResumeSession: (id: string, opts?: { type?: "SESSION" | "COURSE" }) => void;
}

function parseDate(dateStr: string | unknown): Date {
  if (Array.isArray(dateStr)) {
    // Java LocalDateTime serialized as [year, month, day, hour, minute, second?, nano?]
    const [y, mo, d, h = 0, mi = 0, s = 0] = dateStr as number[];
    return new Date(y, mo - 1, d, h, mi, s);
  }
  return new Date(dateStr as string);
}

function formatRelativeTime(dateInput: string | unknown): string {
  const date = parseDate(dateInput);
  if (isNaN(date.getTime())) return "";
  const now = new Date();
  const diffMs = now.getTime() - date.getTime();
  const diffMins = Math.floor(diffMs / 60000);
  const diffHours = Math.floor(diffMs / 3600000);
  const diffDays = Math.floor(diffMs / 86400000);

  if (diffMins < 1) return "gerade eben";
  if (diffMins < 60) return `vor ${diffMins} Min.`;
  if (diffHours < 24) return `vor ${diffHours} Std.`;
  if (diffDays < 7) return diffDays === 1 ? "gestern" : `vor ${diffDays} Tagen`;
  return date.toLocaleDateString("de-DE", { day: "numeric", month: "short" });
}

const STEP_LABELS: Record<string, string> = {
  "input-1": "Grunddaten",
  "input-2": "Aktivitäten",
  "input-2b": "Materialien",
  "course-summary": "Überblick",
  "goals": "Lernziele",
  "ordering": "Reihenfolge der Ziele",
  "skeleton": "Ablauf",
  "timeline": "Ablauf",
  "prepare": "Folien",
  "final-review": "Abschluss",
  "result": "Fertig",
};

/** German status texts for a session card (from the flags of `getSessionStatus`). */
function statusTexts(status: ReturnType<typeof getSessionStatus>) {
  if (status.isFinished) return { label: "Fertig", short: "Fertig" };
  if (status.isReadyForPrep) return { label: "Bereit zur Vorbereitung", short: "Bereit" };
  return { label: "In Arbeit", short: "Entwurf" };
}

export default function SessionsDashboard({ onQuickCreate, onResumeSession }: Props) {
  const { toast } = useToast();
  const [sessions, setSessions] = useState<SessionSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isAuthenticated, setIsAuthenticated] = useState<boolean | null>(null);
  const [collapsedCourses, setCollapsedCourses] = useState<Set<string>>(new Set());
  const [renamingId, setRenamingId] = useState<string | null>(null);
  const [renamingTitle, setRenamingTitle] = useState<string>("");
  /** A session to move to another course; `target` is set when it was dropped on a course. */
  const [movingSession, setMovingSession] = useState<{ id: string; courseId?: string; target?: string } | null>(null);
  /** Open review entries per course (core's review list) and the course whose list is open */
  const [reviewCounts, setReviewCounts] = useState<Record<string, number>>({});
  const [reviewCourse, setReviewCourse] = useState<{ id: string; title?: string } | null>(null);
  const [deletingItem, setDeletingItem] = useState<{ id: string, type: "SESSION" | "COURSE" } | null>(null);
  /** Open while asking for the name(s) of a new course or session. */
  const [quickCreate, setQuickCreate] = useState<QuickCreateTarget | null>(null);

  const toggleCourse = (id: string) => {
    setCollapsedCourses(prev => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  useEffect(() => {
    loadSessions();
  }, []);

  /** Loads the library; refreshes after an action pass silent=true so the list doesn't flash to a spinner. */
  const loadSessions = (silent = false) => {
    if (!silent) setLoading(true);
    Promise.all([listSessions(), listCourses()])
      .then(([sessionsData, coursesData]) => {
        setIsAuthenticated(true);
        const courseSessions = coursesData.map(c => ({
            ...c,
            type: "COURSE"
        }));
        setSessions([...sessionsData, ...courseSessions]);
        loadReviewCounts(coursesData.map(c => c.id));
      })
      .catch((e: any) => {
        if (handleAuthError(e, false)) {
          if (e.status === 401) {
            setIsAuthenticated(false);
          }
        } else {
          setError(e.message);
        }
      })
      .finally(() => setLoading(false));
  };

  /** The review counts are a hint: a course whose list cannot be read simply shows none. */
  const loadReviewCounts = (courseIds: string[]) => {
    Promise.all(courseIds.map(id => listReviews(id).then(r => [id, r.length] as const).catch(() => [id, 0] as const)))
      .then(entries => setReviewCounts(Object.fromEntries(entries)));
  };

  const handleDeleteClick = (e: React.MouseEvent, id: string, type: "SESSION" | "COURSE") => {
    e.stopPropagation();
    setDeletingItem({ id, type });
  };

  const confirmDelete = async () => {
    if (!deletingItem) return;
    try {
      if (deletingItem.type === "COURSE") {
        await deleteCourse(deletingItem.id);
      } else {
        await deleteSession(deletingItem.id);
      }
      loadSessions(true);
    } catch (err: any) {
      toast({ title: "Löschen fehlgeschlagen", description: err.message, variant: "destructive" });
    }
    setDeletingItem(null);
  };

  const handleRenameClick = (e: React.MouseEvent, id: string, currentTitle: string) => {
    e.stopPropagation();
    setRenamingId(id);
    setRenamingTitle(currentTitle);
  };

  const submitRename = async () => {
    if (renamingId && renamingTitle.trim() !== "") {
      const session = sessions.find(s => s.id === renamingId);
      if (session && session.title !== renamingTitle) {
        try {
          if ((session as any).type === "COURSE") {
            await renameCourse(renamingId, renamingTitle.trim());
          } else {
            await renameSession(renamingId, renamingTitle.trim());
          }
          loadSessions(true);
        } catch (err: any) {
          // A-3: use toast instead of alert()
          toast({ title: "Umbenennen fehlgeschlagen", description: err.message, variant: "destructive" });
        }
      }
    }
    setRenamingId(null);
  };

  const handleExportPdf = async (e: React.MouseEvent, id: string) => {
    e.stopPropagation();
    try {
      await downloadPdf(id);
    } catch (err: any) {
      // A-3: use toast instead of alert()
      toast({ title: "PDF-Export fehlgeschlagen", description: err.message, variant: "destructive" });
    }
  };

  const handleExportPptx = async (e: React.MouseEvent, id: string) => {
    e.stopPropagation();
    try {
      await downloadPptx(id);
    } catch (err: any) {
      // A-3: use toast instead of alert()
      toast({ title: "Folien-Export fehlgeschlagen", description: err.message, variant: "destructive" });
    }
  };

  const handleExportCourseZip = async (e: React.MouseEvent, id: string, title: string) => {
    e.stopPropagation();
    try {
      await downloadCourseZip(id, title);
    } catch (err: any) {
      // A-3: use toast instead of alert()
      toast({ title: "Kurs-Export fehlgeschlagen", description: err.message, variant: "destructive" });
    }
  };

  return (
    <div className="min-h-screen bg-background">
      {/* Header: the HESTIA wordmark only; the planner is part of the one platform, not a tool of its own */}
      <div className="border-b border-border/50 bg-card">
        <div className="max-w-5xl mx-auto px-4 sm:px-6 py-4 flex items-center">
          <a href="/" title="Zur HESTIA-Startseite" className="hover:opacity-80 transition-opacity">
            <img src={hestiaLogoLight} alt="HESTIA" className="h-8 w-auto dark:hidden" />
            <img src={hestiaLogoDark} alt="HESTIA" className="h-8 w-auto hidden dark:block" />
          </a>
        </div>
      </div>

      {/* Courses and sessions */}
      <main className="max-w-5xl mx-auto px-4 sm:px-6 py-10">
        {isAuthenticated === false ? (
          <div className="text-center py-24">
            <div className="w-16 h-16 rounded-2xl bg-primary/10 flex items-center justify-center mx-auto mb-6">
              <GraduationCap className="h-8 w-8 text-primary" />
            </div>
            <h2 className="font-display font-semibold text-3xl text-foreground mb-4">Sitzungen planen</h2>
            <p className="text-muted-foreground font-body max-w-lg mx-auto mb-8">
              Melde dich mit deiner TUM-Kennung an, um Kurse und Sitzungen zu planen und zu exportieren.
            </p>
            <Button 
              onClick={() => window.location.href = import.meta.env.BASE_URL + "saml2/discovery"} 
              size="lg" 
              className="rounded-xl shadow-sm text-base px-8 h-12"
            >
              Mit TUM anmelden
            </Button>
          </div>
        ) : loading ? (
          <div className="flex items-center justify-center py-20 text-muted-foreground gap-3">
            <Loader2 className="h-5 w-5 animate-spin" />
            <span className="font-body">Lade Kurse und Sitzungen…</span>
          </div>
        ) : error ? (
          <div className="text-center py-20">
            <p className="text-destructive font-body mb-2">Kurse und Sitzungen konnten nicht geladen werden</p>
            <p className="text-sm text-muted-foreground">{error}</p>
          </div>
        ) : sessions.length === 0 ? (
          <div className="text-center py-24">
            <div className="w-16 h-16 rounded-2xl bg-muted flex items-center justify-center mx-auto mb-4">
              <BookOpen className="h-8 w-8 text-muted-foreground" />
            </div>
            <h2 className="font-display font-semibold text-2xl text-foreground mb-2">Noch nichts geplant</h2>
            <p className="text-muted-foreground font-body mb-6">
              Leg einen Kurs an oder starte direkt mit einer einzelnen Sitzung.
            </p>
            <div className="flex justify-center gap-3">
              <Button variant="outline" onClick={() => setQuickCreate({ kind: "course" })} className="gap-2 rounded-xl">
                <Plus className="h-4 w-4" />
                Neuer Kurs
              </Button>
              <Button id="empty-new-session-btn" onClick={() => setQuickCreate({ kind: "session" })} className="gap-2 rounded-xl shadow-sm">
                <Plus className="h-4 w-4" />
                Neue Sitzung
              </Button>
            </div>
          </div>
        ) : (
          <div>
            <div className="flex items-center justify-between gap-3 mb-4">
              <h2 className="font-display font-semibold text-2xl text-foreground">Meine Kurse und Sitzungen</h2>
              <Button id="new-session-btn" onClick={() => setQuickCreate({ kind: "session" })} className="gap-2 rounded-xl shadow-sm">
                <Plus className="h-4 w-4" />
                Neue Sitzung
              </Button>
            </div>
            <button
              type="button"
              id="new-course-btn"
              onClick={() => setQuickCreate({ kind: "course" })}
              className="mb-4 w-full flex items-center justify-center gap-2 rounded-3xl border-2 border-dashed border-border hover:border-primary/50 hover:bg-primary/5 text-muted-foreground hover:text-primary transition-colors py-3 font-body font-medium"
            >
              <Plus className="h-5 w-5" /> Neuer Kurs
            </button>

            {/* Split items */}
            {(() => {
              // Courses are merged into the same list (type "COURSE") and have no courseId either,
              // so the sections have to be split by type, not by courseId alone
              const isCourse = (s: SessionSummary) => (s as any).type === "COURSE";
              const courses = sessions.filter(isCourse);

              const renderSessionCard = (session: SessionSummary, isChild = false) => (
                <div
                  key={session.id}
                  id={`session-card-${session.id}`}
                  className={`group text-left rounded-2xl border border-border/60 bg-card hover:bg-card/80 hover:border-primary/30 hover:shadow-md hover:shadow-primary/5 transition-all duration-200 p-5 flex items-center gap-4 cursor-pointer ${isChild ? "ml-8" : ""}`}
                  onClick={() => onResumeSession(session.id, { type: (session as any).type === "COURSE" ? "COURSE" : "SESSION" })}
                  draggable={true}
                  onDragStart={(e) => {
                    if (session.id) {
                      e.dataTransfer.setData("text/plain", session.id);
                      e.currentTarget.classList.add("opacity-50");
                    }
                  }}
                  onDragEnd={(e) => {
                    e.currentTarget.classList.remove("opacity-50");
                  }}
                  onDragOver={(e) => {
                    e.preventDefault();
                    // A ring doesn't change the card's size, so nothing below it shifts while dragging
                    e.currentTarget.classList.add("ring-2", "ring-primary");
                  }}
                  onDragLeave={(e) => {
                    if (e.currentTarget.contains(e.relatedTarget as Node)) return;
                    e.currentTarget.classList.remove("ring-2", "ring-primary");
                  }}
                  onDrop={async (e) => {
                    e.preventDefault();
                    e.stopPropagation();
                    e.currentTarget.classList.remove("ring-2", "ring-primary");
                    const draggedId = e.dataTransfer.getData("text/plain");
                    if (draggedId && draggedId !== session.id) {
                      const draggedSession = sessions.find(s => s.id === draggedId);
                      if (!draggedSession || (draggedSession as any).type === "COURSE") return;
                      if (draggedSession.courseId !== session.courseId) {
                        // Another course: confirm first (the move removes links to the old course's goals)
                        setMovingSession({ id: draggedId, courseId: draggedSession.courseId, target: session.courseId });
                        return;
                      }

                      // Place the card right away; the server catches up in the background
                      const reordered = sessions.filter(s => s.id !== draggedId);
                      reordered.splice(reordered.findIndex(s => s.id === session.id), 0, { ...draggedSession, courseId: session.courseId });
                      setSessions(reordered);

                      try {
                        const siblingIds = reordered
                          .filter(s => (s as any).type !== "COURSE" && s.courseId === session.courseId)
                          .map(s => s.id);
                        await reorderSessions(siblingIds);
                      } catch (err: any) {
                        // A-3: use toast instead of alert()
                        toast({ title: "Umsortieren fehlgeschlagen", description: err.message, variant: "destructive" });
                      } finally {
                        loadSessions(true);
                      }
                    }
                  }}
                >
                  {(() => {
                    const status = getSessionStatus(session);
                    return (
                      <div className={`flex-shrink-0 w-10 h-10 rounded-xl flex flex-col items-center justify-center transition-colors gap-0 ${status.iconClass}`}>
                        {status.isFinished ? <CheckCircle2 className="h-4 w-4" /> : status.isReadyForPrep ? <Sparkles className="h-4 w-4" /> : <FileEdit className="h-4 w-4" />}
                        <span className="text-xs font-bold uppercase tracking-wide leading-none mt-0.5">{statusTexts(status).short}</span>
                      </div>
                    );
                  })()}
                  <div className="flex-1 min-w-0">
                    {(() => {
                      const status = getSessionStatus(session);
                      return (
                        <div className="flex items-center gap-2 mb-0.5">
                          <span className="font-display font-semibold text-foreground truncate">{session.title || "Unbenannte Sitzung"}</span>
                          <span className={`flex-shrink-0 text-xs font-medium px-2 py-0.5 rounded-full font-body ${status.statusClass}`}>
                            {statusTexts(status).label}
                          </span>
                          {(session.openReviews ?? 0) > 0 && (
                            <span
                              className="flex-shrink-0 text-xs font-medium px-2 py-0.5 rounded-full font-body bg-amber-500/15 text-amber-700 dark:text-amber-400"
                              title="Ein Lernziel dieser Sitzung wurde geändert oder entfernt"
                            >
                              prüfen ({session.openReviews})
                            </span>
                          )}
                        </div>
                      );
                    })()}
                    <div className="flex items-center gap-3 mt-1.5">
                      <span className="flex items-center gap-1 text-xs text-muted-foreground font-body">
                        <Clock className="h-3 w-3" />
                        {formatRelativeTime(session.updatedAt || session.createdAt)}
                      </span>
                      {session.status === "draft" && session.currentStep && (
                        <span className="text-xs text-muted-foreground font-body">{STEP_LABELS[session.currentStep] ?? session.currentStep}</span>
                      )}
                    </div>
                  </div>
                  <div className="flex items-center gap-2 flex-shrink-0" onClick={e => e.stopPropagation()}>
                    <DropdownMenu>
                      <DropdownMenuTrigger asChild>
                        <Button variant="ghost" size="icon" className="text-muted-foreground/50 hover:text-foreground">
                          <MoreVertical className="h-4 w-4" />
                        </Button>
                      </DropdownMenuTrigger>
                      <DropdownMenuContent align="end" className="w-48 font-body">
                        <DropdownMenuItem onClick={(e) => handleRenameClick(e as any, session.id, session.title || "Unbenannte Sitzung")}>
                          <Pencil className="mr-2 h-4 w-4" /><span>Umbenennen</span>
                        </DropdownMenuItem>
                        {session.status === "complete" && (
                          <>
                            <DropdownMenuItem onClick={(e) => handleExportPptx(e as any, session.id)}><Presentation className="mr-2 h-4 w-4" /><span>Folien exportieren (PPTX)</span></DropdownMenuItem>
                            <DropdownMenuItem onClick={(e) => handleExportPdf(e as any, session.id)}><FileText className="mr-2 h-4 w-4" /><span>Ablauf exportieren (PDF)</span></DropdownMenuItem>
                          </>
                        )}
                        <DropdownMenuItem onClick={() => setMovingSession({ id: session.id, courseId: session.courseId })}>
                          <FolderInput className="mr-2 h-4 w-4" /><span>In anderen Kurs verschieben…</span>
                        </DropdownMenuItem>
                        <DropdownMenuItem onClick={(e) => handleDeleteClick(e as any, session.id, "SESSION")} className="text-destructive focus:text-destructive focus:bg-destructive/10">
                          <Trash2 className="mr-2 h-4 w-4" /><span>Löschen</span>
                        </DropdownMenuItem>
                      </DropdownMenuContent>
                    </DropdownMenu>
                  </div>
                </div>
              );

              return (
                <div className="grid gap-6">
                  {courses.length > 0 && (
                    <div className="space-y-3">
                      <h3 className="font-display font-semibold text-lg text-foreground flex items-center gap-2">
                        <BookOpen className="h-5 w-5 text-primary" /> Kurse
                      </h3>
                      <div className="grid gap-3">
                        {courses.map((course) => {
                          const childSessions = sessions.filter(s => s.courseId === course.id);
                          return (
                            <div
                              key={course.id}
                              className="grid gap-2 border border-border/30 bg-primary/5 p-4 rounded-3xl transition-all duration-200"
                              onDragOver={(e) => {
                                e.preventDefault();
                                e.currentTarget.classList.add("ring-2", "ring-primary", "ring-offset-2");
                              }}
                              onDragLeave={(e) => {
                                if (e.currentTarget.contains(e.relatedTarget as Node)) return;
                                e.currentTarget.classList.remove("ring-2", "ring-primary", "ring-offset-2");
                              }}
                              onDrop={async (e) => {
                                e.preventDefault();
                                e.currentTarget.classList.remove("ring-2", "ring-primary", "ring-offset-2");
                                const sessionId = e.dataTransfer.getData("text/plain");
                                const dragged = sessions.find(s => s.id === sessionId);
                                // Already in this course: nothing to move
                                if (!dragged || (dragged as any).type === "COURSE" || dragged.courseId === course.id) return;
                                // Confirm first (the move removes links to the old course's goals)
                                setMovingSession({ id: sessionId, courseId: dragged.courseId, target: course.id });
                              }}
                            >
                              <div className="flex items-center justify-between pl-2">
                                <div className="flex items-center gap-2 cursor-pointer select-none" onClick={() => toggleCourse(course.id)}>
                                  <div className="text-muted-foreground hover:text-foreground transition-colors p-1 -ml-1 rounded-md hover:bg-foreground/5">
                                    {collapsedCourses.has(course.id) ? <ChevronRight className="h-5 w-5" /> : <ChevronDown className="h-5 w-5" />}
                                  </div>
                                  <div>
                                    <h4 className="font-display font-semibold text-foreground text-lg hover:underline decoration-primary/30 decoration-2 underline-offset-4">{courseLabel(course)}</h4>
                                    <p className="text-sm text-muted-foreground font-body">Angelegt {formatRelativeTime(course.createdAt)} • {childSessions.length} {childSessions.length === 1 ? 'Sitzung' : 'Sitzungen'}</p>
                                  </div>
                                </div>
                                <div className="flex items-center gap-2">
                                  {(reviewCounts[course.id] ?? 0) > 0 && (
                                    <Button
                                      variant="outline"
                                      size="sm"
                                      onClick={() => setReviewCourse({ id: course.id, title: courseLabel(course) })}
                                      className="gap-2 bg-amber-500/10 border-amber-500/40 text-amber-700 dark:text-amber-400 hover:bg-amber-500/20"
                                    >
                                      {reviewCounts[course.id]} zu prüfen
                                    </Button>
                                  )}
                                  <Button
                                    variant="outline"
                                    size="sm"
                                    onClick={() => setQuickCreate({
                                      kind: "session",
                                      courseId: course.personal ? undefined : course.id,
                                      courseTitle: courseLabel(course),
                                      suggestedTitle: `Sitzung ${childSessions.length + 1}`,
                                    })}
                                    className="gap-2 bg-background"
                                  >
                                    <Plus className="h-3 w-3" /> Sitzung hinzufügen
                                  </Button>
                                  <DropdownMenu>
                                    <DropdownMenuTrigger asChild>
                                      <Button variant="ghost" size="icon" className="text-muted-foreground hover:text-foreground">
                                        <MoreVertical className="h-4 w-4" />
                                      </Button>
                                    </DropdownMenuTrigger>
                                    <DropdownMenuContent align="end" className="w-56 font-body">
                                      {!course.personal && (
                                        <>
                                          <DropdownMenuItem onClick={(e) => handleRenameClick(e as any, course.id, course.title || "Unbenannter Kurs")}>
                                            <Pencil className="mr-2 h-4 w-4" /><span>Umbenennen</span>
                                          </DropdownMenuItem>
                                          <DropdownMenuItem onClick={() => onResumeSession(course.id, { type: "COURSE" })}>
                                            <FileEdit className="mr-2 h-4 w-4" /><span>Kurseinstellungen bearbeiten</span>
                                          </DropdownMenuItem>
                                        </>
                                      )}
                                      <DropdownMenuItem onClick={(e) => handleExportCourseZip(e as any, course.id, course.title)}>
                                        <Presentation className="mr-2 h-4 w-4" /><span>Alle Materialien exportieren (.zip)</span>
                                      </DropdownMenuItem>
                                      {!course.personal && course.role === "OWNER" && (
                                        <DropdownMenuItem onClick={(e) => handleDeleteClick(e as any, course.id, "COURSE")} className="text-destructive focus:text-destructive focus:bg-destructive/10">
                                          <Trash2 className="mr-2 h-4 w-4" /><span>Kurs löschen</span>
                                        </DropdownMenuItem>
                                      )}
                                    </DropdownMenuContent>
                                  </DropdownMenu>
                                </div>
                              </div>
                              {!collapsedCourses.has(course.id) && childSessions.length > 0 && (
                                <div className="grid gap-2 mt-2">
                                  {childSessions.map(s => renderSessionCard(s, true))}
                                </div>
                              )}
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  )}

                </div>
              );
            })()}
          </div>
        )}
      </main>

      <ReviewListDialog
        courseId={reviewCourse?.id ?? null}
        courseTitle={reviewCourse?.title}
        onOpenChange={(open) => !open && setReviewCourse(null)}
        onChanged={() => loadSessions(true)}
      />

      <MoveSessionDialog
        open={movingSession !== null}
        onOpenChange={(open) => !open && setMovingSession(null)}
        currentCourseId={movingSession?.courseId}
        initialCourseId={movingSession?.target}
        onMove={async (course) => {
          if (!movingSession) return;
          try {
            await moveSessionToCourse(movingSession.id, course.id);
          } finally {
            loadSessions(true);
          }
        }}
      />

      <QuickCreateDialog
        target={quickCreate}
        onOpenChange={(open) => !open && setQuickCreate(null)}
        onCreate={({ courseTitle, sessionTitle }) => onQuickCreate({
          sessionTitle,
          newCourseTitle: courseTitle,
          courseId: quickCreate?.kind === "session" ? quickCreate.courseId : undefined,
        })}
      />

      {/* Delete Dialog */}
      <AlertDialog open={deletingItem !== null} onOpenChange={(open) => !open && setDeletingItem(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Wirklich löschen?</AlertDialogTitle>
            <AlertDialogDescription>
              {deletingItem?.type === "COURSE" ? (() => {
                // C-1: show child session names so user knows what they're deleting
                const children = sessions.filter(s => s.courseId === deletingItem.id);
                return (
                  <>
                    Das lässt sich nicht rückgängig machen. Der Kurs wird endgültig gelöscht
                    {children.length > 0 ? (
                      <>, mit {children.length === 1 ? "seiner" : "seinen"} <strong>{children.length} {children.length === 1 ? "Sitzung" : "Sitzungen"}</strong>: {children.map(c => c.title || "Unbenannt").join(", ")}.</>
                    ) : (
                      "."
                    )}
                    {" "}Klausuren, Materialien und Lernziele dieses Kurses werden ebenfalls gelöscht.
                  </>
                );
              })() : "Das lässt sich nicht rückgängig machen. Die Sitzung wird endgültig gelöscht."}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel onClick={() => setDeletingItem(null)}>Abbrechen</AlertDialogCancel>
            <AlertDialogAction onClick={confirmDelete} variant="destructive">Löschen</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      {/* Rename Dialog */}
      <Dialog open={renamingId !== null} onOpenChange={(open) => !open && setRenamingId(null)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Umbenennen</DialogTitle>
          </DialogHeader>
          <div className="py-4">
            <Input
              value={renamingTitle}
              onChange={(e) => setRenamingTitle(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter") submitRename();
              }}
              autoFocus
            />
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setRenamingId(null)}>Abbrechen</Button>
            {/* I-3: disable Save when the field is empty so it can't silently no-op */}
            <Button onClick={submitRename} disabled={renamingTitle.trim() === ""}>Speichern</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
