package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import java.util.Map;

final class ClusterConfigTemplateReferenceBuilder {

    ClusterConfigTemplateRef clickHouseConfigTemplate(ClusterCreateNamePlan names) {
        return new ClusterConfigTemplateRef(
                names.namespace(),
                names.clickHouseConfigTemplateName(),
                ClusterResourceComponent.CLUSTER,
                ClusterCreateConstants.PACKAGE_NAMESPACE_PROPERTY,
                ClusterCreateConstants.DEFAULT_PACKAGE_NAMESPACE,
                "clickhouse-" + ClusterCreateConstants.CLICKHOUSE_VERSION + "-config-template",
                ClusterCreateLabels.ownership(names.clusterId(), names.clusterName(), ClusterCreateConstants.CLUSTER_COMPONENT),
                Map.of(ClusterCreateConstants.DEFAULT_CONTAINER_VERSION_ANNOTATION, ClusterCreateConstants.CLICKHOUSE_VERSION));
    }
}
