import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { getAiConsent, getMe, grantAiConsent, revokeAiConsent } from "@/lib/api/api-client";
import type { AiConsent, Me } from "@/lib/api/api-client";
import { setMaxUploadBytes } from "@/lib/parsing/pdf-precheck";

export const meKey = ["me"] as const;

/**
 * The signed-in user. Also the session probe the sign-in gate waits on: a 401 makes
 * `apiRequest` send the browser to the SAML login.
 */
export function useMe() {
  return useQuery({
    queryKey: meKey,
    queryFn: async () => {
      const me = (await getMe()) as Me;
      setMaxUploadBytes(me.max_upload_bytes);
      return me;
    },
    // A missing session is not a transient failure; retrying just delays the login.
    retry: false,
    staleTime: 60_000,
  });
}

/** Drop cached server state on sign-out so the next user never sees it. */
export function useResetOnSignOut() {
  const qc = useQueryClient();
  return () => qc.clear();
}

export const aiConsentKey = ["ai-consent"] as const;

/** The user consent to external AI models (status and notice text). */
export function useAiConsent() {
  return useQuery({
    queryKey: aiConsentKey,
    queryFn: async () => (await getAiConsent()) as AiConsent,
    retry: false,
    staleTime: 60_000,
  });
}

/** Grant (true) or withdraw (false) the consent; the cached status follows the answer. */
export function useSetAiConsent() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (grant: boolean) => (grant ? grantAiConsent() : revokeAiConsent()),
    onSuccess: (status) => qc.setQueryData(aiConsentKey, status),
  });
}
