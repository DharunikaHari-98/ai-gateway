package gateway;

import java.io.IOException;

public interface Provider {
    String name();

    String complete(String prompt) throws IOException;
}
