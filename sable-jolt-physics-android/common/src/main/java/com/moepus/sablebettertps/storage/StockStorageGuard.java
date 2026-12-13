package com.moepus.sablebettertps.storage;

import java.io.IOException;
import java.nio.file.*;

/**
 * Utility guard from SableBetterTPS. Event wiring is platform-specific and omitted in this merged build.
 */
public final class StockStorageGuard {
    private StockStorageGuard() {}

    static void check(Path directory) throws IOException {
        if (Files.notExists(directory)) return;
        try (var files = Files.newDirectoryStream(directory, ".tx_*")) {
            for (var file : files) {
                if (!file.getFileName().toString().endsWith(".tmp"))
                    throw new IllegalStateException("storage engine recovery required for " + file + " before opening this world");
            }
        }
    }
}
