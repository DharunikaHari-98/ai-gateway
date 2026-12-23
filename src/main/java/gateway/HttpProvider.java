package gateway;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Calls any OpenAI-compatible chat completions endpoint. */
public class HttpProvider implements Provider {
    private final String name, url, apiKey, model;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public HttpProvider(String name, String url, String apiKey, String model) {
        this.name = name;
        this.url = url;
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String name() { return name; }

    @Override
    public String complete(String prompt) throws IOException {
        String body = "{\"model\":\"" + Json.escape(model) + "\",\"messages\":[{\"role\":\"user\",\"content\":\""
                + Json.escape(prompt) + "\"}]}";
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) throw new IOException(name + " returned " + res.statusCode());
            String content = Json.field(res.body(), "content");
            if (content == null) throw new IOException(name + " gave no content");
            return content;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }
}
