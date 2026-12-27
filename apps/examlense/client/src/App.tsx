import { Suspense, useEffect, type ReactNode } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Route, Routes, useLocation } from "react-router-dom";
import { Toaster as Sonner } from "@/components/ui/sonner";
import { Toaster } from "@/components/ui/toaster";
import { TooltipProvider } from "@/components/ui/tooltip";
import { Navigate } from "react-router-dom";
import NotFound from "./pages/NotFound.tsx";
import Exams from "./pages/exams/Exams.tsx";
import { SignInGate } from "./pages/sign-in/SignInGate.tsx";
import { lazyPage, preloadWhenIdle } from "./lib/lazy-page.ts";
import ErrorBoundary from "./components/shared/chrome/ErrorBoundary.tsx";
import { AiConsentDialog } from "./components/shared/chrome/AiConsentDialog.tsx";
import { UploadConfirmationDialog } from "./components/shared/chrome/UploadConfirmationDialog.tsx";
import { InactivityNoticeDialog } from "./components/shared/chrome/InactivityNoticeDialog.tsx";
import { FeedbackButton, type FeedbackClasses } from "./components/shared/chrome/FeedbackButton.tsx";

// The exam list is the start page and stays in the main bundle; every other page is its own chunk.
const ExamEdit = lazyPage(() => import("./pages/exam-edit/ExamEdit.tsx"));
const GradeRoute = lazyPage(() => import("./pages/exam-grading/GradeRoute.tsx"));
const ExamResults = lazyPage(() => import("./pages/exam-results/ExamResults.tsx"));
const AdminRoute = lazyPage(() =>
  import("./pages/admin/AdminRoute.tsx").then((m) => ({ default: m.AdminRoute })),
);

const queryClient = new QueryClient();

const FEEDBACK_CLASSES: FeedbackClasses = {
  button:
    "rounded-full bg-primary px-4 py-2 text-sm font-medium text-primary-foreground shadow-lg hover:bg-primary/90",
  panel: "rounded-lg border border-border bg-background p-5 text-foreground shadow-xl",
  primary:
    "rounded-md bg-primary px-4 py-2 text-sm font-medium text-primary-foreground hover:bg-primary/90 disabled:opacity-50",
  secondary: "rounded-md border border-input px-4 py-2 text-sm hover:bg-accent hover:text-accent-foreground",
  input: "rounded-md border border-input bg-background px-3 py-2 text-sm",
  muted: "text-muted-foreground",
  error: "text-destructive",
};

// Vite's BASE_URL carries a trailing slash (e.g. "/examlense/"). React Router expects a
// basename WITHOUT one — with the slash, "/examlense" (no trailing slash) fails to match and
// no route renders, so the "/" → "/exams" redirect never fires. Strip it; fall back to "/".
const routerBasename = import.meta.env.BASE_URL.replace(/\/$/, "") || "/";

const PageFailed = () => (
  <div role="alert" className="flex min-h-dvh flex-col items-center justify-center gap-4 bg-hestia-bg p-6 text-center">
    <p>Die Seite konnte nicht geladen werden.</p>
    <button type="button" className={FEEDBACK_CLASSES.primary} onClick={() => window.location.reload()}>
      Neu laden
    </button>
  </div>
);

const PageErrorBoundary = ({ children }: { children: ReactNode }) => (
  <ErrorBoundary resetKey={useLocation().pathname} fallback={<PageFailed />}>
    {children}
  </ErrorBoundary>
);

const AppRoutes = () => {
  // Not the admin page: only a few users ever open it.
  useEffect(() => preloadWhenIdle([ExamEdit, ExamResults, GradeRoute]), []);

  return (
    <BrowserRouter basename={routerBasename}>
      <PageErrorBoundary>
      <Suspense fallback={<div className="min-h-dvh bg-hestia-bg" />}>
        <Routes>
          <Route path="/" element={<Navigate to="/exams" replace />} />
          <Route path="/exams" element={<Exams />} />
          <Route path="/exams/:id/edit" element={<ExamEdit />} />
          <Route path="/exams/:id/grade" element={<GradeRoute />} />
          <Route path="/exams/:id/results" element={<ExamResults />} />
          <Route path="/admin" element={<AdminRoute />} />
          <Route path="/admin/feedback" element={<Navigate to="/admin" replace />} />
          {/* ADD ALL CUSTOM ROUTES ABOVE THE CATCH-ALL "*" ROUTE */}
          <Route path="*" element={<NotFound />} />
        </Routes>
      </Suspense>
      </PageErrorBoundary>
    </BrowserRouter>
  );
};

const App = () => (
  <QueryClientProvider client={queryClient}>
    <TooltipProvider>
      <Toaster />
      <Sonner />
      {/* Inside the query provider: the gate resolves the session via useMe(). */}
      <SignInGate>
        <AiConsentDialog />
        <UploadConfirmationDialog />
        <InactivityNoticeDialog />
        <AppRoutes />
        {/* Exam pages carry the exam id in their path; the course is not sent from here. */}
        <FeedbackButton tool="EXAMLENSE" classes={FEEDBACK_CLASSES} />
      </SignInGate>
    </TooltipProvider>
  </QueryClientProvider>
);

export default App;
