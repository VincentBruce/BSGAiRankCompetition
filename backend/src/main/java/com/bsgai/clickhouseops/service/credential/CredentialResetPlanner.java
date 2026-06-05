package com.bsgai.clickhouseops.service.credential;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class CredentialResetPlanner {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ClusterCreateProperties properties;

    public CredentialResetPlanner(ClusterCreateProperties properties) {
        this.properties = properties;
    }

    public List<TaskStepPlan> taskSteps() {
        return List.of(
                new TaskStepPlan("READ_CURRENT_CREDENTIAL", "secret:credential"),
                new TaskStepPlan("GENERATE_NEW_CREDENTIAL", "credential:generated"),
                new TaskStepPlan("MARK_CREDENTIAL_RESETTING", "credential:status"),
                new TaskStepPlan("UPDATE_CLICKHOUSE_CREDENTIAL", "clickhouse:admin"),
                new TaskStepPlan("UPDATE_CREDENTIAL_SECRET", "secret:credential"),
                new TaskStepPlan("VERIFY_NEW_CREDENTIAL", "clickhouse:admin"),
                new TaskStepPlan("WRITE_SUCCESS_AUDIT", "audit:credential"));
    }

    public JsonNode taskParams(Cluster cluster, Credential credential) {
        ObjectNode params = JSON.objectNode();
        params.put("clusterId", cluster.id());
        params.put("clusterName", cluster.name());
        params.put("namespace", cluster.namespace());
        params.put("username", credential.username());
        params.put("credentialSecretName", credential.secretName());
        params.put("credentialSecretKey", credential.secretKey());
        params.put("replicas", cluster.chReplicas());
        return params;
    }

    ClickHouseConnectionTarget connectionTarget(
            String clusterName,
            String namespace,
            int replicaIndex,
            String username,
            String credential) {
        String unitSetName = clusterName + "-clickhouse";
        String unitName = unitSetName + "-" + replicaIndex;
        String headlessService = unitSetName + "-headless-svc";
        String jdbcUrl = properties.getJdbcUrlTemplate()
                .replace("{unitName}", unitName)
                .replace("{headlessService}", headlessService)
                .replace("{namespace}", namespace);
        return new ClickHouseConnectionTarget(jdbcUrl, username, credential);
    }
}
