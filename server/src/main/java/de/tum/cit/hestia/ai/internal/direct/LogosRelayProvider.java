package de.tum.cit.hestia.ai.internal.direct;

/**
 * A model called over Logos' OpenAI-compatible Chat Completions API with the Logos credentials and a
 * forced tool: either an external model that Logos relays to its provider (the content still reaches
 * the provider, so the model stays external and needs consent) or one of Logos' own models
 * (provider name "logos").
 */
final class LogosRelayProvider implements DirectProvider {

    private final String apiKey;
    private final String model;
    private final String providerName;
    private final ProviderHttpCaller caller;
    private final ProviderHttpCaller.Adapter adapter;

    LogosRelayProvider(String apiKey, String baseUrl, String completionsPath, String providerName, String model) {
        this.apiKey = apiKey;
        this.model = model;
        this.providerName = providerName;
        this.caller = new ProviderHttpCaller("Logos (" + providerName + ")", baseUrl);
        this.adapter = ChatCompletionsClient.adapter(completionsPath);
    }

    @Override public String name() { return providerName; }

    @Override
    public ChatResponse chat(ChatRequest req) {
        return caller.call(adapter, apiKey, model, name(), req);
    }
}
