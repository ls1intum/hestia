package de.tum.cit.hestia.assessment.ai;

import java.util.List;
import java.util.Optional;

import static de.tum.cit.hestia.assessment.ai.ProviderKind.ANTHROPIC;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.GEMINI;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.LOGOS;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.OPENAI;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.RETIRED;

public final class SolverStrategies {

    /**
     * TUM's Qwen 4 on Logos: no consent needed, nothing leaves TUM. Chosen in the December 2026
     * comparison of the TUM models (solves best, fastest, sees figures). Pinned: the default stays
     * fixed so results stay comparable, and changes only by a deliberate maintainer decision.
     */
    public static final String DEFAULT_ID = "qwen4-35b-a3b";

    private static final StrategyRegistry<SolverStrategy> REGISTRY =
        new StrategyRegistry<>(SolverStrategy::id, DEFAULT_ID);

    static {
        REGISTRY.register(new SolverStrategy(
            "qwen4-35b-a3b",
            "Qwen 4 35B A3B (TUM)",
            "Open-source vision model served by TUM's Logos gateway; sees figures.",
            "Qwen/Qwen4-35B-A3B",
            LOGOS,
            true,
            // Not measured yet through Logos; recorded like Qwen 3.8, which answered without reasoning tokens.
            "off"
        ));
        REGISTRY.register(new SolverStrategy(
            "gpt-oss-120b",
            "GPT-OSS 120B (TUM)",
            "Open-weight reasoning model served by TUM's Logos gateway; text only.",
            "openai/gpt-oss-120b",
            LOGOS,
            false,
            // Reasoning effort defaults to medium.
            "medium"
        ));
        REGISTRY.register(new SolverStrategy(
            "qwen3.8-27b",
            "Qwen 3.8 27B (TUM)",
            "Open-source vision model served by TUM's Logos gateway; sees figures.",
            "Qwen/Qwen3.8-27B",
            LOGOS,
            true,
            // Answered without reasoning tokens through Logos.
            "off"
        ));
        REGISTRY.register(new SolverStrategy(
            "gemini-3.5-flash",
            "Gemini 3.5 Flash (Google)",
            "Google Gemini model for fast exam solving.",
            "gemini-3.5-flash",
            GEMINI,
            true,
            // thinking_level defaults to medium (was high on Gemini 3 Flash Preview).
            "medium"
        ));
        REGISTRY.register(new SolverStrategy(
            "gpt-5.5",
            "GPT-5.5 (OpenAI)",
            "OpenAI frontier model for complex reasoning and tool-heavy work.",
            "gpt-5.5",
            OPENAI,
            true,
            // reasoning.effort defaults to medium.
            "medium"
        ));
        REGISTRY.register(new SolverStrategy(
            "claude-opus-4-8",
            "Claude Opus 4.8 (Anthropic)",
            "Anthropic flagship model for complex reasoning and long-context work.",
            "claude-opus-4-8",
            ANTHROPIC,
            true,
            // Omitting `thinking` on Opus 4.8 runs the model without it.
            "off"
        ));
        // Retired models: exams created before the catalog change still
        // reference these ids, so they stay resolvable but hidden. The GWDG
        // entries are tombstones — the OpenAI-compatible transport they used is
        // gone, so resolving one yields a label but calling it fails loudly.
        REGISTRY.legacy(new SolverStrategy(
            "qwen3.6-35b-a3b",
            "Qwen 3.6 35B A3B (GWDG)",
            "GWDG-hosted Qwen 3.6 mixture-of-experts model.",
            "qwen3.6-35b-a3b",
            RETIRED,
            true,
            null
        ));
        REGISTRY.legacy(new SolverStrategy(
            "gemini-2.5-flash",
            "Gemini 2.5 Flash (Google)",
            "Google Gemini model for fast exam solving.",
            "gemini-2.5-flash",
            GEMINI,
            true,
            // Predates thinking_level: defaults to a self-adjusting budget.
            "dynamic"
        ));
        REGISTRY.legacy(new SolverStrategy(
            "mistral-large-3-675b-instruct-2512",
            "Mistral Large 3 675B (GWDG)",
            "GWDG-hosted large reasoning model.",
            "mistral-large-3-675b-instruct-2512",
            RETIRED,
            true,
            null
        ));
        REGISTRY.legacy(new SolverStrategy(
            "gemma-4-31b-it",
            "Gemma 4 31B Instruct (GWDG)",
            "GWDG-hosted instruction-tuned model.",
            "gemma-4-31b-it",
            RETIRED,
            false,
            null
        ));
        REGISTRY.legacy(new SolverStrategy(
            "qwen3.5-397b-a17b",
            "Qwen 3.5 397B A17B (GWDG)",
            "GWDG-hosted Qwen 3.5 large mixture-of-experts model.",
            "qwen3.5-397b-a17b",
            RETIRED,
            false,
            null
        ));
    }

    private SolverStrategies() {}

    public static List<SolverStrategy> all() { return REGISTRY.all(); }

    public static SolverStrategy resolve(String id) { return REGISTRY.resolve(id); }

    public static Optional<SolverStrategy> find(String id) { return REGISTRY.find(id); }
}
