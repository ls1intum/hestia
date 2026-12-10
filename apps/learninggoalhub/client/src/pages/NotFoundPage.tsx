import { Link } from "react-router-dom";
import { useI18n } from "../hooks/use-language.tsx";

/** Shown for an unknown address or a course that does not exist (any more). */
export default function NotFoundPage({ message }: { message?: string }) {
  const { t } = useI18n();
  return (
    <div className="mx-auto flex max-w-5xl flex-col items-start gap-3 py-12">
      <h1 className="text-2xl">{t.common.notFound.title}</h1>
      <p className="text-sm text-hestia-text-muted">{message ?? t.common.notFound.message}</p>
      <Link to="/" className="text-sm font-semibold text-hestia-primary hover:underline">
        {t.common.notFound.back}
      </Link>
    </div>
  );
}
