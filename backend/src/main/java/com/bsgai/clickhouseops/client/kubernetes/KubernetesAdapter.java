package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.client.common.ExternalSystem;

public interface KubernetesAdapter extends AutoCloseable {

    ExternalSystem system();

    void validateConfiguration();

    @Override
    void close();
}
