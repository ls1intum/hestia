import { useEffect, useRef, useState } from "react";
import type { DragEvent, FormEvent, ReactNode } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import Button from "../components/Button.tsx";
import MarkdownText from "../components/MarkdownText.tsx";
import { useI18n } from "../hooks/use-language.tsx";
import {
  ACCEPTED_EXTENSIONS,
  MAX_FILES,
  fetchMe,
  fetchMine,
  fetchTerms,
  fileSelectionError,
  formatBytes,
  formatDate,
  submit,
} from "../lib/intake.ts";

/**
 * First step of the workflow: the teacher uploads the material of a past course. Shows the terms
 * of use, the required confirmation and the two research consents (both unchecked by default, the
 * replication package off by default).
 */
export default function IntakePage() {
  const { t } = useI18n();
  const tp = t.intake.page;
  const queryClient = useQueryClient();
  const terms = useQuery({ queryKey: ["intake", "terms"], queryFn: fetchTerms });
  const me = useQuery({ queryKey: ["intake", "me"], queryFn: fetchMe });
  const mine = useQuery({ queryKey: ["intake", "mine"], queryFn: fetchMine });

  const [files, setFiles] = useState<File[]>([]);
  const [courseTitle, setCourseTitle] = useState("");
  const [confirmedTerms, setConfirmedTerms] = useState(false);
  const [consentResearch, setConsentResearch] = useState(false);
  const [consentReplicationPackage, setConsentReplicationPackage] = useState(false);
  const [contactEmail, setContactEmail] = useState("");
  const [emailTouched, setEmailTouched] = useState(false);
  const [note, setNote] = useState("");
  const [dragging, setDragging] = useState(false);
  const [termsOpen, setTermsOpen] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);

  // Suggest the address from the login until the user types their own.
  const suggestedEmail = me.data?.suggestedEmail;
  useEffect(() => {
    if (!emailTouched && suggestedEmail) setContactEmail(suggestedEmail);
  }, [suggestedEmail, emailTouched]);

  const upload = useMutation({
    mutationFn: submit,
    onSuccess: () => {
      setFiles([]);
      if (fileInput.current) fileInput.current.value = "";
      setCourseTitle("");
      setNote("");
      setConfirmedTerms(false);
      setConsentResearch(false);
      setConsentReplicationPackage(false);
      void queryClient.invalidateQueries({ queryKey: ["intake", "mine"] });
    },
  });

  const addFiles = (list: FileList | null) => {
    const chosen = [...files, ...Array.from(list ?? [])].filter(
      (f, i, all) => all.findIndex((g) => g.name === f.name && g.size === f.size) === i,
    );
    setFiles(chosen);
  };

  const removeFile = (file: File) => {
    setFiles(files.filter((f) => f !== file));
  };

  const onDrop = (event: DragEvent) => {
    event.preventDefault();
    setDragging(false);
    addFiles(event.dataTransfer.files);
  };

  // Derived on every render, so the message follows the language.
  const fileError = fileSelectionError(files);
  const canSubmit = terms.data != null && files.length > 0 && fileError == null && confirmedTerms && !upload.isPending;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!canSubmit || !terms.data) return;
    upload.mutate({
      terms: terms.data,
      files,
      confirmedTerms,
      consentResearch,
      consentReplicationPackage,
      courseTitle,
      contactEmail,
      note,
    });
  };

  return (
    <div className="mx-auto max-w-3xl">
      <header className="mb-8 pt-4 text-center">
        <p className="mb-2 text-xs font-semibold uppercase tracking-wider text-hestia-primary">{tp.step}</p>
        <h1 className="font-display text-3xl font-bold">{tp.heading}</h1>
        <p className="mx-auto mt-3 max-w-xl text-hestia-text-muted">{tp.intro}</p>
      </header>

      {upload.isSuccess ? (
        <section className="rounded-lg border border-hestia-border bg-hestia-surface p-8 text-center" role="status">
          <h2 className="font-display text-2xl font-bold">{tp.thanks}</h2>
          <p className="mx-auto mt-2 max-w-md text-hestia-text-muted">{tp.received}</p>
          <Button variant="secondary" size="lg" className="mt-6" onClick={() => upload.reset()}>
            {tp.uploadMore}
          </Button>
        </section>
      ) : (
        <form onSubmit={onSubmit} className="space-y-6 rounded-lg border border-hestia-border bg-hestia-surface p-6">
          <div>
            <label htmlFor="intake-course" className="mb-1 block text-sm font-semibold">
              {tp.courseLabel} <span className="font-normal text-hestia-text-muted">{tp.optional}</span>
            </label>
            <input
              id="intake-course"
              value={courseTitle}
              maxLength={300}
              onChange={(e) => setCourseTitle(e.target.value)}
              placeholder={tp.coursePlaceholder}
              className="w-full rounded-md border border-hestia-border bg-hestia-bg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <span className="mb-1 block text-sm font-semibold">{tp.filesLabel}</span>
            <div
              onDragOver={(e) => {
                e.preventDefault();
                setDragging(true);
              }}
              onDragLeave={() => setDragging(false)}
              onDrop={onDrop}
              className={`flex flex-col items-center justify-center rounded-lg border-2 border-dashed px-6 py-10 text-center transition-colors ${
                dragging ? "border-hestia-primary bg-hestia-primary-muted" : "border-hestia-border"
              }`}
            >
              <p className="text-sm">{tp.dropHint}</p>
              <Button variant="secondary" size="md" className="mt-2" onClick={() => fileInput.current?.click()}>
                {tp.chooseFiles}
              </Button>
              <input
                ref={fileInput}
                id="intake-files"
                type="file"
                multiple
                accept={ACCEPTED_EXTENSIONS.join(",")}
                onChange={(e) => addFiles(e.target.files)}
                className="sr-only"
                aria-label={tp.chooseFiles}
              />
              <p className="mt-3 text-xs text-hestia-text-muted">
                {tp.limits(MAX_FILES)}
              </p>
            </div>
            {files.length > 0 && (
              <ul className="mt-3 divide-y divide-hestia-border rounded-md border border-hestia-border text-sm">
                {files.map((f) => (
                  <li key={f.name + f.size} className="flex items-center justify-between gap-3 px-3 py-2">
                    <span className="truncate">
                      {f.name} <span className="text-hestia-text-muted">({formatBytes(f.size)})</span>
                    </span>
                    <Button variant="ghost" size="sm" onClick={() => removeFile(f)} aria-label={tp.removeFile(f.name)}>
                      {tp.remove}
                    </Button>
                  </li>
                ))}
              </ul>
            )}
            {fileError && <p className="mt-2 text-sm text-hestia-danger">{fileError}</p>}
          </div>

          <fieldset className="space-y-3">
            <legend className="mb-1 text-sm font-semibold">{tp.research}</legend>
            <Check checked={consentResearch} onChange={setConsentResearch}>
              <strong>{tp.researchTitle}</strong> {tp.researchText}
            </Check>
            <Check checked={consentReplicationPackage} onChange={setConsentReplicationPackage}>
              <strong>{tp.replicationTitle}</strong> {tp.replicationText}
            </Check>
          </fieldset>

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="intake-email" className="mb-1 block text-sm font-semibold">
                {tp.emailLabel}
              </label>
              <input
                id="intake-email"
                type="email"
                value={contactEmail}
                onChange={(e) => {
                  setEmailTouched(true);
                  setContactEmail(e.target.value);
                }}
                className="w-full rounded-md border border-hestia-border bg-hestia-bg px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="intake-note" className="mb-1 block text-sm font-semibold">
                {tp.noteLabel} <span className="font-normal text-hestia-text-muted">{tp.optional}</span>
              </label>
              <input
                id="intake-note"
                value={note}
                maxLength={4000}
                onChange={(e) => setNote(e.target.value)}
                placeholder={tp.notePlaceholder}
                className="w-full rounded-md border border-hestia-border bg-hestia-bg px-3 py-2 text-sm"
              />
            </div>
          </div>

          <div className="rounded-md border border-hestia-border bg-hestia-bg p-4">
            <Check checked={confirmedTerms} onChange={setConfirmedTerms}>
              {tp.acceptBefore}{" "}
              <button
                type="button"
                onClick={() => setTermsOpen((open) => !open)}
                className="text-hestia-primary underline"
                aria-expanded={termsOpen}
                aria-controls="intake-terms"
              >
                {tp.terms}
              </button>
              {tp.acceptAfter}
            </Check>
            {termsOpen && (
              <div
                id="intake-terms"
                className="mt-3 max-h-80 overflow-y-auto border-t border-hestia-border pt-3 pr-2"
                tabIndex={0}
                aria-label={tp.terms}
              >
                {terms.isPending && <p className="text-sm text-hestia-text-muted">{tp.loading}</p>}
                {terms.error && <p className="text-sm text-hestia-danger">{terms.error.message}</p>}
                {terms.data && <MarkdownText text={terms.data.text ?? ""} />}
              </div>
            )}
          </div>

          {upload.error && <p className="text-sm text-hestia-danger">{upload.error.message}</p>}

          <div className="flex justify-end">
            <Button type="submit" size="lg" disabled={!canSubmit}>
              {upload.isPending ? tp.uploading : tp.upload}
            </Button>
          </div>
        </form>
      )}

      {mine.data && mine.data.length > 0 && (
        <section className="mt-10">
          <h2 className="mb-2 text-lg font-semibold">{tp.previous}</h2>
          <ul className="space-y-2">
            {mine.data.map((s) => (
              <li key={s.id} className="rounded-md border border-hestia-border bg-hestia-surface px-4 py-2 text-sm">
                <div className="flex justify-between gap-3">
                  <span className="font-medium">{s.courseTitle ?? tp.untitled}</span>
                  <span className="text-hestia-text-muted">{formatDate(s.createdAt)}</span>
                </div>
                <div className="text-hestia-text-muted">{s.files?.map((f) => f.name).join(", ")}</div>
              </li>
            ))}
          </ul>
        </section>
      )}
      <p className="mt-6 text-center text-xs text-hestia-text-muted">{tp.withdraw}</p>
    </div>
  );
}

function Check({
  checked,
  onChange,
  children,
}: {
  checked: boolean;
  onChange: (value: boolean) => void;
  children: ReactNode;
}) {
  return (
    <label className="flex items-start gap-3 text-sm leading-relaxed">
      <input
        type="checkbox"
        checked={checked}
        onChange={(e) => onChange(e.target.checked)}
        className="mt-1 h-4 w-4 shrink-0 accent-[var(--hestia-primary)]"
      />
      <span>{children}</span>
    </label>
  );
}
