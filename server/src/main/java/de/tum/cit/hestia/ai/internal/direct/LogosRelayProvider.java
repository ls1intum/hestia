package de.tum.cit.hestia.ai.internal.direct;

/**
 * An external model that the Logos gateway relays to its provider, called over Logos'
 * OpenAI-compatible Chat Completions API with the Logos credentials. The content still reaches the
 * provider, so the model stays external and needs consent.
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
