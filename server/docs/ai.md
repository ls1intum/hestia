# AI module

The `ai` module of the hestia server is the only place that talks to a language model. The domain
modules (`materials`, `teaching`, `assessment`) call it through its public types in
`de.tum.cit.hestia.ai`; everything below `ai.internal` is private to the module. It has no
controllers and no URL prefix: a module that needs an endpoint (for example ExamLense's consent
dialog) adds a thin controller of its own.

```bash
./gradlew :server:test --tests 'de.tum.cit.hestia.ai.*'   # from the repository root; needs a container runtime
```

## Where calls go

| Provider | Used for | Consent | Settings |
| --- | --- | --- | --- |
| Logos (TUM AET gateway, OpenAI-compatible) | everything by default: chat and vision in materials and teaching | not needed | `spring.ai.openai.*`, key `LOGOS_API_KEY`; defaults in `ai.internal.HestiaLlmDefaults` |
| OpenAI, Anthropic through Logos | ExamLense's benchmark models listed in `hestia.ai.logos-routes` | required | `HESTIA_AI_LOGOS_ROUTES` (`<provider>:<model>=<Logos model id>`, comma-separated); Logos key and URL as above |
| OpenAI, Anthropic, Google Gemini (direct) | ExamLense's benchmark models without a Logos route | required | `hestia.ai.{openai,anthropic,gemini}.*` in `modules/ai.yml`, keys `OPENAI_API_KEY`, `ANTHROPIC_API_KEY`, `GEMINI_API_KEY` (blank = provider off) |

An external model stays external when Logos relays it: its content still reaches the provider
(Microsoft Azure for OpenAI models, Anthropic), so it still needs consent and is logged with its
provider (`OPENAI`, `ANTHROPIC`) and the model id Logos answered with. A route wins over a direct key.
Relayed calls use Logos' Chat Completions API with a forced function tool; PDFs go as `file` parts.
Gemini has no route because Logos does not offer it; it runs only with `GEMINI_API_KEY`.

A Logos model (`ModelRef.logos`, `Provider.LOGOS`) is called through Spring AI's chat client unless
the request carries a tool: then it goes through the same Chat Completions path with a forced
function tool. It stays non-external (no consent) and is logged as `LOGOS` like any other Logos call.
ExamLense's open-source strategies (`gpt-oss-120b`, `qwen4-35b-a3b`, `qwen3.8-27b`) use this path.

The provider host names appear only in `ai.internal` and the configuration.

**Temperature and limits.** `LlmRequest.temperature` (null = `spring.ai.openai.chat.options.temperature`,
0.0 by default) is sent for Logos' own models on both paths. An external model, relayed or native,
gets none and runs at its provider's default: the catalogue's reasoning models (GPT-5.5, for
example) accept no other value. `LlmRequest.limits` (connect and read timeout, attempts) applies on
every path; without it, Spring AI's path uses the application's retry settings and the Chat
Completions and native path uses 10 s connect, 8 min read and 3 attempts (`ProviderHttpCaller`).

**Default models are pinned.** ExamLense's default parser, solver and judge
(`ParserStrategies.DEFAULT_ID`, `SolverStrategies.DEFAULT_ID`) stay fixed so results stay comparable
over time. They change only by a deliberate maintainer decision, never as routine maintenance; a new
model is added to the catalogue as a selectable option first.

## API

- `LlmGateway.chat(LlmRequest)`: one call. The request names the calling `module`, a `purpose`, the
  core course if any, the job it belongs to, the model (`ModelRef`; default Logos model when
  omitted), the prompt (`LlmContent`: text, images as data URLs, files) and optionally a tool
  that forces structured output (direct providers and Logos). `LlmResponse` carries the text or the tool
  arguments and the token usage.
- `LlmJobs`: a job is one unit of work a person starts (read in an exam, let one model solve it),
  however many calls it takes. `check`/`admit` enforce per-user limits over a rolling 24 hours
  (`hestia.ai.job-limits.<purpose>`, 0 = off; by default `exam-parse` 10, `exam-solve` 30,
  `exam-solution` 10 and `exam-grade` 30, env `HESTIA_AI_LIMIT_EXAM_PARSE`, `HESTIA_AI_LIMIT_EXAM_SOLVE`,
  `HESTIA_AI_LIMIT_EXAM_SOLUTION`, `HESTIA_AI_LIMIT_EXAM_GRADE`). Calls name their job, so tokens add up
  per job.
- `ConsentApi`: the logged-in user's consent to external models (`ConsentScope.EXTERNAL_MODELS`):
  notice, status, grant, revoke.
- `ModelCatalog`: the configured Logos models and which direct providers have a key.

## Guarantees

- **No external call without consent.** A call to a direct provider is refused with
  `ConsentRequiredException` (HTTP 428) before anything leaves the server, unless the call's user
  currently consents. The user is the job's (background work) or the logged-in one; a call with
  neither is refused. Admitting a job for an external model checks the same.
- **Consent log.** `ai.consent_event` is append-only (the application role may not update or delete
  rows); the current state is a user's latest row. A consent counts only for the notice version it
  was given for: the notice text is versioned in `resources/ai/consent-external-models-<version>.md`,
  and a changed text gets a new version and asks again.
- **Cost attribution.** Every answered call is written to `ai.llm_call` (job, user, course, module,
  purpose, provider, model, prompt and completion tokens), every admitted job to `ai.llm_job`.
- Background work must carry `OrgContext` (as everywhere); without it a call is not logged and an
  external call is refused.

## Tables

`ai.llm_job`, `ai.llm_call`, `ai.consent_event` (migration `V10__ai_baseline.sql`), each with
`org_id` and row-level security like every table.
