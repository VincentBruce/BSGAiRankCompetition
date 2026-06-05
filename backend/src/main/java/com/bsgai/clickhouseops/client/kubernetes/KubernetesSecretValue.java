package com.bsgai.clickhouseops.client.kubernetes;

public record KubernetesSecretValue(String value, String resourceVersion) {

    @Override
    public String toString() {
        return "KubernetesSecretValue[value=<redacted>, resourceVersion=" + resourceVersion + "]";
    }
}
