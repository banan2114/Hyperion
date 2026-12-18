package dev.hyperion.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ConfigFileStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void replacesCompleteDocumentWithoutTemporaryFiles() throws Exception {
        Path config = tempDir.resolve("nested/hyperion-config.json");
        ConfigFileStore.writeAtomically(config, "{\"value\":1}");
        ConfigFileStore.writeAtomically(config, "{\"value\":2}");
        assertEquals("{\"value\":2}", Files.readString(config));
        try (Stream<Path> files = Files.list(config.getParent())) {
            assertEquals(1, files.count(), "temporary files must be cleaned up");
        }
    }

    @Test
    void failedWriteDoesNotTruncateExistingFile() throws Exception {
        Path parentFile = tempDir.resolve("not-a-directory");
        Files.writeString(parentFile, "known-good");
        Path config = parentFile.resolve("config.json");
        assertThrows(Exception.class, () -> ConfigFileStore.writeAtomically(config, "bad"));
        assertEquals("known-good", Files.readString(parentFile));
    }
}
