package gateway;

import java.io.IOException;

/** Fake AI model so the gateway runs with no API key. It can be told to fail. */
public class MockProvider implements Provider {
    private final String name;
    private volatile boolean failing;

    public MockProvider(String name, boolean failing) {
        this.name = name;
        this.failing = failing;
    }

    public void setFailing(boolean f) { this.failing = f; }

    @Override
    public String name() { return name; }

    @Override
    public String complete(String prompt) throws IOException {
        if (failing) throw new IOException(name + " is down");
        return "[" + name + "] echo: " + prompt;
    }
}
