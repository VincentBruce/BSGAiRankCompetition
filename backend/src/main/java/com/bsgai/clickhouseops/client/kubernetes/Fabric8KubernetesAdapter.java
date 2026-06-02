package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.config.external.KubernetesExternalProperties;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import java.nio.file.Files;
import java.nio.file.Path;

public class Fabric8KubernetesAdapter implements KubernetesAdapter {

    private final KubernetesExternalProperties properties;
    private KubernetesClient client;

    public Fabric8KubernetesAdapter(KubernetesExternalProperties properties) {
        this.properties = properties;
    }

    @Override
    public ExternalSystem system() {
        return ExternalSystem.KUBERNETES;
    }

    @Override
    public synchronized void validateConfiguration() {
        client();
    }

    synchronized KubernetesClient client() {
        if (client == null) {
            client = createClient();
        }
        return client;
    }

    @Override
    public synchronized void close() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    private KubernetesClient createClient() {
        try {
            Config config = switch (properties.getMode()) {
                case IN_CLUSTER -> inClusterConfig();
                case KUBECONFIG -> kubeconfigConfig();
            };
            return new KubernetesClientBuilder().withConfig(config).build();
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    private Config inClusterConfig() {
        Config config = Config.autoConfigure(null);
        config.setNamespace(properties.getDefaultNamespace());
        config.setConnectionTimeout(toMillis(properties.getConnectTimeout()));
        config.setRequestTimeout(toMillis(properties.getRequestTimeout()));
        return config;
    }

    private Config kubeconfigConfig() {
        Path path = Path.of(properties.getKubeconfigPath());
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw KubernetesExceptionMapper.misconfigured("Kubernetes client configuration is unavailable.");
        }

        try {
            Config config = Config.fromKubeconfig(null, path.toFile());
            return new ConfigBuilder(config)
                    .withNamespace(properties.getDefaultNamespace())
                    .withConnectionTimeout(toMillis(properties.getConnectTimeout()))
                    .withRequestTimeout(toMillis(properties.getRequestTimeout()))
                    .build();
        } catch (RuntimeException exception) {
            throw KubernetesExceptionMapper.misconfigured("Kubernetes client configuration is invalid.");
        }
    }

    private int toMillis(java.time.Duration duration) {
        return Math.toIntExact(duration.toMillis());
    }
}
