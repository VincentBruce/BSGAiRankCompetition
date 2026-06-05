package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesExistingResource;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ClusterCreatePreflightService {

    private final ClusterRepository clusterRepository;
    private final KubernetesAdapter kubernetesAdapter;
    private final ClusterCreatePlanner planner;
    private final ClusterCreateResidualResourcePlanner residualResourcePlanner = new ClusterCreateResidualResourcePlanner();

    public ClusterCreatePreflightService(
            ClusterRepository clusterRepository,
            KubernetesAdapter kubernetesAdapter,
            ClusterCreatePlanner planner) {
        this.clusterRepository = clusterRepository;
        this.kubernetesAdapter = kubernetesAdapter;
        this.planner = planner;
    }

    public ClusterCreatePreflightResult preflight(ClusterCreateCommand command) {
        if (clusterRepository.findActiveByName(command.namespace(), command.name()).isPresent()) {
            return ClusterCreatePreflightResult.failed(
                    ClusterCreatePreflightFailureReason.ACTIVE_CLUSTER_EXISTS,
                    null,
                    "Active cluster already exists.");
        }
        ClusterCreatePlan plan = planner.createPlan(command);
        try {
            if (!kubernetesAdapter.namespaceExists(command.namespace())) {
                return ClusterCreatePreflightResult.failed(
                        ClusterCreatePreflightFailureReason.NAMESPACE_NOT_FOUND,
                        null,
                        "Namespace does not exist.");
            }
            List<KubernetesExistingResource> existingResources = kubernetesAdapter.findExistingResources(
                    command.namespace(),
                    residualResourcePlanner.resourceRefs(plan));
            if (!existingResources.isEmpty()) {
                KubernetesExistingResource blocker = existingResources.getFirst();
                return ClusterCreatePreflightResult.failed(
                        ClusterCreatePreflightFailureReason.RESIDUAL_RESOURCE_EXISTS,
                        blocker,
                        "Residual Kubernetes resource exists.");
            }
            return ClusterCreatePreflightResult.passed();
        } catch (ExternalSystemException exception) {
            return ClusterCreatePreflightResult.failed(
                    ClusterCreatePreflightFailureReason.KUBERNETES_READ_FAILED,
                    null,
                    exception.getMessage());
        }
    }
}
