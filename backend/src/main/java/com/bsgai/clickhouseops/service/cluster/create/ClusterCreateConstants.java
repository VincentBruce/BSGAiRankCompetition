package com.bsgai.clickhouseops.service.cluster.create;

final class ClusterCreateConstants {

    static final String API_VERSION_UNIT_OPERATOR = "upm.syntropycloud.io/v1alpha2";
    static final String API_VERSION_CORE = "v1";
    static final String API_VERSION_POD_MONITOR = "monitoring.coreos.com/v1";
    static final String CLICKHOUSE_VERSION = "26.3.9.8";
    static final int KEEPER_REPLICAS = 3;
    static final String MANAGED_BY_LABEL = "app.kubernetes.io/managed-by";
    static final String MANAGED_BY_VALUE = "clickhouse-ops";
    static final String CLUSTER_ID_LABEL = "clickhouse-ops.upm.io/cluster-id";
    static final String CLUSTER_NAME_LABEL = "clickhouse-ops.upm.io/cluster-name";
    static final String COMPONENT_LABEL = "clickhouse-ops.upm.io/component";
    static final String SERVICE_GROUP_NAME_LABEL = "upm.api/service-group.name";
    static final String SERVICE_GROUP_TYPE_LABEL = "upm.api/service-group.type";
    static final String SERVICE_TYPE_LABEL = "upm.api/service.type";
    static final String SERVICE_GROUP_TYPE = "clickhouse-sg";
    static final String CLICKHOUSE_SERVICE_TYPE = "clickhouse";
    static final String KEEPER_SERVICE_TYPE = "clickhouse-keeper";
    static final String CLUSTER_COMPONENT = "cluster";
    static final String AES_SECRET_KEY = "AES_SECRET_KEY";
    static final String PASSWORD_KEY = "password";
    static final String DEFAULT_PACKAGE_NAMESPACE = "upm-system";
    static final String PACKAGE_NAMESPACE_PROPERTY = "clickhouse-ops.cluster-create.package-namespace";
    static final String DEFAULT_CONTAINER_VERSION_ANNOTATION = "kubectl.kubernetes.io/default-container-version";

    private ClusterCreateConstants() {
    }
}
