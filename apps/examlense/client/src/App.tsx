import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { Toaster as Sonner } from "@/components/ui/sonner";
import { Toaster } from "@/components/ui/toaster";
import { TooltipProvider } from "@/components/ui/tooltip";
import { Navigate } from "react-router-dom";
import NotFound from "./pages/NotFound.tsx";
import Exams from "./pages/exams/Exams.tsx";
import ExamEdit from "./pages/exam-edit/ExamEdit.tsx";
import GradeRoute from "./pages/exam-grading/GradeRoute.tsx";
import ExamResults from "./pages/exam-results/ExamResults.tsx";
import { SignInGate } from "./pages/sign-in/SignInGate.tsx";
import { AdminRoute } from "./pages/admin/AdminRoute.tsx";
import { AiConsentDialog } from "./components/shared/chrome/AiConsentDialog.tsx";
import { UploadConfirmationDialog } from "./components/shared/chrome/UploadConfirmationDialog.tsx";
import { InactivityNoticeDialog } from "./components/shared/chrome/InactivityNoticeDialog.tsx";
import { FeedbackButton, type FeedbackClasses } from "./components/shared/chrome/FeedbackButton.tsx";
import { LegalLinks } from "./components/shared/chrome/LegalLinks.tsx";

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

const AppRoutes = () => {
  return (
    <BrowserRouter basename={routerBasename}>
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
      <LegalLinks />
    </TooltipProvider>
  </QueryClientProvider>
);

export default App;
