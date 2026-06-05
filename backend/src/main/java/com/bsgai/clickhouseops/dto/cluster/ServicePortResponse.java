package com.bsgai.clickhouseops.dto.cluster;

public record ServicePortResponse(
        String name,
        int port,
        String protocol) {
}
