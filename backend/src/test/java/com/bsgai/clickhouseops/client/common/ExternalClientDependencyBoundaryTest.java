package com.bsgai.clickhouseops.client.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExternalClientDependencyBoundaryTest {

    @Test
    void lowLevelExternalClientsAreNotInjectedOutsideClientPackage() throws IOException {
        List<String> violations;
        try (var files = Files.walk(Path.of("src/main/java/com/bsgai/clickhouseops"))) {
            violations = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.toString().contains("/client/"))
                    .filter(path -> containsForbiddenClientReference(path))
                    .map(Path::toString)
                    .toList();
        }

        assertThat(violations).isEmpty();
    }

    @Test
    void controllerServiceTaskAndRepositoryLayersDoNotReferenceExternalAdapters() throws IOException {
        List<String> violations;
        try (var files = Files.walk(Path.of("src/main/java/com/bsgai/clickhouseops"))) {
            violations = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(this::isBusinessLayerPath)
                    .filter(path -> contains(path, "com.bsgai.clickhouseops.client"))
                    .map(Path::toString)
                    .toList();
        }

        assertThat(violations).isEmpty();
    }

    private boolean isBusinessLayerPath(Path path) {
        String normalized = path.toString();
        return normalized.contains("/controller/")
                || normalized.contains("/service/")
                || normalized.contains("/task/")
                || normalized.contains("/repository/");
    }

    private boolean containsForbiddenClientReference(Path path) {
        return contains(path, "io.fabric8.kubernetes.client.KubernetesClient")
                || contains(path, "org.springframework.web.client.RestClient")
                || contains(path, "java.sql.DriverManager")
                || contains(path, "com.clickhouse.jdbc");
    }

    private boolean contains(Path path, String text) {
        try {
            return Files.readString(path).contains(text);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to inspect source file", exception);
        }
    }
}
