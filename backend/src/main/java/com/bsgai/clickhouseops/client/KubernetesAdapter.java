package com.bsgai.clickhouseops.client;

public interface KubernetesAdapter extends AutoCloseable {

    ExternalSystem system();

    void validateConfiguration();

    @Override
    void close();
}
