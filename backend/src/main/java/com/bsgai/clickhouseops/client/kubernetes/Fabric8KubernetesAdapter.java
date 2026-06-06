package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.client.common.ExternalExceptionSanitizer;
import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.config.external.KubernetesExternalProperties;
import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.OwnerReference;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServicePort;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public class Fabric8KubernetesAdapter implements KubernetesAdapter {

    private static final String UNITSET_KIND = "UnitSet";
    private static final String UNIT_KIND = "Unit";
    private static final String POD_TEMPLATE_KIND = "PodTemplate";
    private static final String DEFAULT_CUSTOM_RESOURCE_API_VERSION = "upm.syntropycloud.io/v1alpha2";
    private static final String DEFAULT_CORE_API_VERSION = "v1";
    private static final int EVENT_MESSAGE_LIMIT = 500;

    private final KubernetesExternalProperties properties;
    private final KubernetesResourceClient fixedResourceClient;
    private KubernetesClient client;

    public Fabric8KubernetesAdapter(KubernetesExternalProperties properties) {
        this.properties = properties;
        this.fixedResourceClient = null;
    }

    Fabric8KubernetesAdapter(KubernetesResourceClient resourceClient) {
        this.properties = null;
        this.fixedResourceClient = resourceClient;
    }

    @Override
    public ExternalSystem system() {
        return ExternalSystem.KUBERNETES;
    }

    @Override
    public synchronized void validateConfiguration() {
        client();
    }

    @Override
    public Map<String, KubernetesReadinessSnapshot> readReadiness(
            List<KubernetesClusterRef> clusters,
            Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
        try {
            Map<String, KubernetesReadinessSnapshot> result = new LinkedHashMap<>();
            Map<String, List<KubernetesUnitSetSnapshot>> unitSetsByClusterId =
                    readUnitSetsForReadiness(resourcesByClusterId);
            for (KubernetesClusterRef cluster : clusters) {
                result.put(cluster.id(), readinessFromUnitSets(unitSetsByClusterId.getOrDefault(cluster.id(), List.of())));
            }
            return result;
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    private Map<String, List<KubernetesUnitSetSnapshot>> readUnitSetsForReadiness(
            Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
        List<KubernetesResourceRef> refs = resourcesByClusterId.values().stream()
                .flatMap(List::stream)
                .filter(Fabric8KubernetesAdapter::isUnitSetRef)
                .toList();
        Map<KubernetesResourceRef, KubernetesUnitSetSnapshot> snapshots = new LinkedHashMap<>();
        Map<UnitSetListKey, List<KubernetesResourceRef>> refsByListKey = refs.stream()
                .collect(Collectors.groupingBy(
                        ref -> new UnitSetListKey(ref.apiVersion(), ref.namespace()),
                        LinkedHashMap::new,
                        Collectors.toList()));
        for (Map.Entry<UnitSetListKey, List<KubernetesResourceRef>> entry : refsByListKey.entrySet()) {
            Map<String, KubernetesResourceRef> refsByName = entry.getValue().stream()
                    .collect(Collectors.toMap(KubernetesResourceRef::name, ref -> ref, (left, right) -> left));
            resourceClient().listGeneric(
                            entry.getKey().apiVersion(),
                            UNITSET_KIND,
                            entry.getKey().namespace(),
                            Map.of(KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE))
                    .stream()
                    .filter(resource -> refsByName.containsKey(metadata(resource).getName()))
                    .forEach(resource -> {
                        KubernetesResourceRef ref = refsByName.get(metadata(resource).getName());
                        snapshots.put(ref, toUnitSetSnapshot(ref, resource));
                    });
        }
        refs.stream()
                .filter(ref -> !snapshots.containsKey(ref))
                .forEach(ref -> snapshots.put(ref, toUnitSetSnapshot(ref, resourceClient().getGeneric(ref))));

        Map<String, List<KubernetesUnitSetSnapshot>> result = new LinkedHashMap<>();
        snapshots.forEach((ref, snapshot) -> {
            if (snapshot != null) {
                result.computeIfAbsent(ref.clusterId(), ignored -> new ArrayList<>()).add(snapshot);
            }
        });
        return result;
    }

    @Override
    public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
        try {
            return unitSetRefs.stream()
                    .filter(Fabric8KubernetesAdapter::isUnitSetRef)
                    .map(ref -> toUnitSetSnapshot(ref, resourceClient().getGeneric(ref)))
                    .filter(Objects::nonNull)
                    .toList();
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesClusterResourcesSnapshot readResources(
            KubernetesClusterRef cluster,
            List<KubernetesResourceRef> topLevelResourceRefs) {
        try {
            List<KubernetesUnitSetSnapshot> unitSets = readUnitSets(topLevelResourceRefs);
            Map<String, String> unitSetComponents = unitSetComponents(topLevelResourceRefs, unitSets);
            List<GenericKubernetesResource> unitResources = discoverUnits(cluster, unitSetComponents.keySet());
            List<KubernetesUnitSnapshot> units = unitResources.stream()
                    .map(unit -> toUnitSnapshot(unit, unitSetComponents))
                    .filter(Objects::nonNull)
                    .toList();
            Map<String, String> unitComponents = units.stream()
                    .collect(Collectors.toMap(KubernetesUnitSnapshot::name, KubernetesUnitSnapshot::component, (left, right) -> left));

            List<KubernetesPodSnapshot> pods = discoverPods(cluster, unitComponents).stream()
                    .map(pod -> toPodSnapshot(pod, unitComponents))
                    .filter(Objects::nonNull)
                    .toList();
            List<KubernetesServiceSnapshot> services = discoverServices(cluster, unitSetComponents).stream()
                    .map(service -> toServiceSnapshot(service, unitSetComponents))
                    .filter(Objects::nonNull)
                    .toList();
            List<KubernetesPodTemplateSnapshot> podTemplates = discoverPodTemplates(cluster, unitSetComponents).stream()
                    .map(template -> toPodTemplateSnapshot(template, unitSetComponents))
                    .filter(Objects::nonNull)
                    .toList();
            PvcDiscoveryResult pvcResult = discoverPvcs(cluster, units, unitComponents);

            return new KubernetesClusterResourcesSnapshot(
                    unitSets,
                    units,
                    pods,
                    services,
                    pvcResult.pvcs(),
                    podTemplates,
                    pvcResult.unattributedCount());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public List<KubernetesEventSnapshot> readEvents(
            KubernetesClusterRef cluster,
            List<KubernetesResourceRef> topLevelResourceRefs,
            int limit) {
        try {
            Set<ResourceObjectKey> relatedObjects = relatedObjects(cluster, topLevelResourceRefs);
            return resourceClient().listEvents(cluster.namespace()).stream()
                    .filter(event -> relatedObjects.contains(involvedObjectKey(event)))
                    .map(this::toEventSnapshot)
                    .sorted(this::compareEventLastSeenDescNullLast)
                    .limit(limit)
                    .toList();
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public boolean namespaceExists(String namespace) {
        try {
            return resourceClient().namespaceExists(namespace);
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public List<KubernetesExistingResource> findExistingResources(
            String namespace,
            List<KubernetesResourceRef> resourceRefs) {
        try {
            List<KubernetesExistingResource> existing = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (KubernetesResourceRef ref : resourceRefs) {
                String key = ref.apiVersion() + "|" + ref.kind() + "|" + ref.namespace() + "|" + ref.name();
                if (!namespace.equals(ref.namespace()) || !seen.add(key)) {
                    continue;
                }
                if (resourceClient().resourceExists(ref)) {
                    existing.add(new KubernetesExistingResource(ref.kind(), ref.namespace(), ref.name()));
                }
            }
            return existing;
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult applyUnitSet(KubernetesUnitSetApplyRequest request) {
        try {
            KubernetesResourceRef ref = unitSetRef(request);
            GenericKubernetesResource existing = readGenericTarget(ref);
            if (existing != null && !isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, UNITSET_KIND, request.namespace(), request.name());
            }
            resourceClient().applyGeneric(toUnitSetResource(request));
            return operationResult(KubernetesOperationStatus.APPLIED, UNITSET_KIND, request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult deleteUnitSet(KubernetesUnitSetDeleteRequest request) {
        try {
            KubernetesResourceRef ref = new KubernetesResourceRef(
                    request.clusterId(),
                    UNITSET_KIND,
                    request.apiVersion(),
                    request.name(),
                    request.namespace(),
                    null);
            GenericKubernetesResource existing = readGenericTarget(ref);
            if (existing == null) {
                return operationResult(KubernetesOperationStatus.NOT_FOUND, UNITSET_KIND, request.namespace(), request.name());
            }
            if (!isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, UNITSET_KIND, request.namespace(), request.name());
            }
            KubernetesOperationStatus status = deleteGenericTarget(ref)
                    ? KubernetesOperationStatus.DELETED
                    : KubernetesOperationStatus.NOT_FOUND;
            return operationResult(status, UNITSET_KIND, request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult applySecret(KubernetesSecretApplyRequest request) {
        try {
            Secret existing = readSecretTarget(request.namespace(), request.name());
            if (existing != null && !isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, "Secret", request.namespace(), request.name());
            }
            resourceClient().applySecret(toSecretResource(request));
            return operationResult(KubernetesOperationStatus.APPLIED, "Secret", request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw sanitizeSecretException(exception, request);
        } catch (Exception exception) {
            throw sanitizeSecretException(KubernetesExceptionMapper.map(exception), request);
        }
    }

    @Override
    public Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
        try {
            Secret existing = readSecretTarget(request.namespace(), request.name());
            if (existing == null || !isOwnedByControlPlane(existing, request.clusterId())) {
                return Optional.empty();
            }
            return secretValue(existing, request.key());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public Optional<KubernetesConfigMapSnapshot> readConfigMap(String namespace, String name) {
        try {
            ConfigMap configMap = readConfigMapTarget(namespace, name);
            if (configMap == null) {
                return Optional.empty();
            }
            return Optional.of(new KubernetesConfigMapSnapshot(
                    namespace,
                    name,
                    configMap.getData() == null ? Map.of() : configMap.getData()));
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult applyConfigMap(KubernetesConfigMapApplyRequest request) {
        try {
            ConfigMap existing = readConfigMapTarget(request.namespace(), request.name());
            if (existing != null && !isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, "ConfigMap", request.namespace(), request.name());
            }
            resourceClient().applyConfigMap(toConfigMapResource(request));
            return operationResult(KubernetesOperationStatus.APPLIED, "ConfigMap", request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult deleteConfigMap(KubernetesConfigMapDeleteRequest request) {
        try {
            ConfigMap existing = readConfigMapTarget(request.namespace(), request.name());
            if (existing == null) {
                return operationResult(KubernetesOperationStatus.NOT_FOUND, "ConfigMap", request.namespace(), request.name());
            }
            if (!isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, "ConfigMap", request.namespace(), request.name());
            }
            KubernetesOperationStatus status = deleteConfigMapTarget(request.namespace(), request.name())
                    ? KubernetesOperationStatus.DELETED
                    : KubernetesOperationStatus.NOT_FOUND;
            return operationResult(status, "ConfigMap", request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult deleteSecret(KubernetesSecretDeleteRequest request) {
        try {
            Secret existing = readSecretTarget(request.namespace(), request.name());
            if (existing == null) {
                return operationResult(KubernetesOperationStatus.NOT_FOUND, "Secret", request.namespace(), request.name());
            }
            if (!isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, "Secret", request.namespace(), request.name());
            }
            KubernetesOperationStatus status = deleteSecretTarget(request.namespace(), request.name())
                    ? KubernetesOperationStatus.DELETED
                    : KubernetesOperationStatus.NOT_FOUND;
            return operationResult(status, "Secret", request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
    }

    @Override
    public KubernetesOperationResult deletePod(KubernetesPodDeleteRequest request) {
        try {
            Pod existing = readPodTarget(request.namespace(), request.name());
            if (existing == null) {
                return operationResult(KubernetesOperationStatus.NOT_FOUND, "Pod", request.namespace(), request.name());
            }
            if (!isOwnedByControlPlane(existing, request.clusterId())) {
                return operationResult(KubernetesOperationStatus.OWNERSHIP_MISMATCH, "Pod", request.namespace(), request.name());
            }
            KubernetesOperationStatus status = deletePodTarget(request.namespace(), request.name())
                    ? KubernetesOperationStatus.DELETED
                    : KubernetesOperationStatus.NOT_FOUND;
            return operationResult(status, "Pod", request.namespace(), request.name());
        } catch (ExternalSystemException exception) {
            throw exception;
        } catch (Exception exception) {
            throw KubernetesExceptionMapper.map(exception);
        }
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

    private KubernetesResourceClient resourceClient() {
        if (fixedResourceClient != null) {
            return fixedResourceClient;
        }
        return new Fabric8KubernetesResourceClient(client());
    }

    private KubernetesResourceRef unitSetRef(KubernetesUnitSetApplyRequest request) {
        return new KubernetesResourceRef(
                request.clusterId(),
                UNITSET_KIND,
                request.apiVersion(),
                request.name(),
                request.namespace(),
                request.component().sourceValue());
    }

    private GenericKubernetesResource readGenericTarget(KubernetesResourceRef ref) {
        try {
            return resourceClient().getGeneric(ref);
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return null;
            }
            throw exception;
        }
    }

    private Secret readSecretTarget(String namespace, String name) {
        try {
            return resourceClient().getSecret(namespace, name);
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return null;
            }
            throw exception;
        }
    }

    private ConfigMap readConfigMapTarget(String namespace, String name) {
        try {
            return resourceClient().getConfigMap(namespace, name);
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return null;
            }
            throw exception;
        }
    }

    private boolean deleteGenericTarget(KubernetesResourceRef ref) {
        try {
            resourceClient().deleteGeneric(ref);
            return true;
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return false;
            }
            throw exception;
        }
    }

    private boolean deleteSecretTarget(String namespace, String name) {
        try {
            resourceClient().deleteSecret(namespace, name);
            return true;
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return false;
            }
            throw exception;
        }
    }

    private boolean deleteConfigMapTarget(String namespace, String name) {
        try {
            resourceClient().deleteConfigMap(namespace, name);
            return true;
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return false;
            }
            throw exception;
        }
    }

    private boolean deletePodTarget(String namespace, String name) {
        try {
            resourceClient().deletePod(namespace, name);
            return true;
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return false;
            }
            throw exception;
        }
    }

    private Pod readPodTarget(String namespace, String name) {
        try {
            return resourceClient().getPod(namespace, name);
        } catch (Exception exception) {
            if (isNotFound(exception)) {
                return null;
            }
            throw exception;
        }
    }

    private boolean isNotFound(Exception exception) {
        if (exception instanceof ExternalSystemException externalException) {
            return externalException.getType() == ExternalErrorType.NOT_FOUND;
        }
        return KubernetesExceptionMapper.map(exception).getType() == ExternalErrorType.NOT_FOUND;
    }

    private GenericKubernetesResource toUnitSetResource(KubernetesUnitSetApplyRequest request) {
        GenericKubernetesResource resource = new GenericKubernetesResource();
        resource.setApiVersion(request.apiVersion());
        resource.setKind(UNITSET_KIND);
        Map<String, String> labels = new LinkedHashMap<>(request.labels());
        labels.putAll(managedLabels(request.clusterId(), request.clusterName(), request.component()));
        resource.setMetadata(operationMetadata(
                request.namespace(),
                request.name(),
                labels,
                request.annotations()));
        resource.setAdditionalProperty("spec", request.spec());
        return resource;
    }

    private Secret toSecretResource(KubernetesSecretApplyRequest request) {
        Secret secret = new Secret();
        secret.setApiVersion("v1");
        secret.setKind("Secret");
        secret.setType("Opaque");
        secret.setMetadata(operationMetadata(
                request.namespace(),
                request.name(),
                managedLabels(request.clusterId(), request.clusterName(), request.component()),
                request.annotations()));
        if (!request.stringData().isEmpty()) {
            secret.setStringData(request.stringData());
        }
        if (!request.data().isEmpty()) {
            secret.setData(request.data());
        }
        return secret;
    }

    private ConfigMap toConfigMapResource(KubernetesConfigMapApplyRequest request) {
        ConfigMap configMap = new ConfigMap();
        configMap.setApiVersion("v1");
        configMap.setKind("ConfigMap");
        Map<String, String> labels = new LinkedHashMap<>(request.labels());
        labels.putAll(managedLabels(request.clusterId(), request.clusterName(), request.component()));
        configMap.setMetadata(operationMetadata(
                request.namespace(),
                request.name(),
                labels,
                request.annotations()));
        configMap.setData(request.data());
        return configMap;
    }

    private ObjectMeta operationMetadata(
            String namespace,
            String name,
            Map<String, String> labels,
            Map<String, String> annotations) {
        ObjectMeta metadata = new ObjectMeta();
        metadata.setNamespace(namespace);
        metadata.setName(name);
        metadata.setLabels(labels);
        metadata.setAnnotations(annotations);
        return metadata;
    }

    private Map<String, String> managedLabels(
            String clusterId,
            String clusterName,
            KubernetesResourceComponent component) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(KubernetesLabels.CLUSTER_ID, clusterId);
        labels.put(KubernetesLabels.CLUSTER_NAME, clusterName);
        labels.put(KubernetesLabels.COMPONENT, component.sourceValue());
        labels.put(KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE);
        return labels;
    }

    private boolean isOwnedByControlPlane(io.fabric8.kubernetes.api.model.HasMetadata resource, String clusterId) {
        ObjectMeta metadata = metadata(resource);
        Map<String, String> labels = metadata.getLabels() == null ? Map.of() : metadata.getLabels();
        return KubernetesLabels.MANAGED_BY_VALUE.equals(labels.get(KubernetesLabels.MANAGED_BY))
                && clusterId.equals(labels.get(KubernetesLabels.CLUSTER_ID));
    }

    private KubernetesOperationResult operationResult(
            KubernetesOperationStatus status,
            String kind,
            String namespace,
            String name) {
        return new KubernetesOperationResult(status, kind, namespace, name);
    }

    private ExternalSystemException sanitizeSecretException(
            ExternalSystemException exception,
            KubernetesSecretApplyRequest request) {
        String message = exception.getMessage();
        if (containsSecretValue(message, request.stringData()) || containsSecretValue(message, request.data())) {
            return ExternalSystemException.of(
                    ExternalSystem.KUBERNETES,
                    exception.getType(),
                    "Kubernetes credential resource operation failed.");
        }
        return exception;
    }

    private boolean containsSecretValue(String message, Map<String, String> values) {
        if (message == null || values.isEmpty()) {
            return false;
        }
        return values.values().stream()
                .filter(value -> value != null && !value.isBlank())
                .anyMatch(message::contains);
    }

    private Optional<KubernetesSecretValue> secretValue(Secret secret, String key) {
        if (secret.getStringData() != null && secret.getStringData().containsKey(key)) {
            return Optional.of(new KubernetesSecretValue(
                    secret.getStringData().get(key),
                    metadata(secret).getResourceVersion()));
        }
        if (secret.getData() == null || !secret.getData().containsKey(key)) {
            return Optional.empty();
        }
        byte[] decoded = Base64.getDecoder().decode(secret.getData().get(key));
        return Optional.of(new KubernetesSecretValue(
                new String(decoded, StandardCharsets.UTF_8),
                metadata(secret).getResourceVersion()));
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

    private static boolean isUnitSetRef(KubernetesResourceRef ref) {
        return UNITSET_KIND.equals(ref.kind());
    }

    private KubernetesReadinessSnapshot readinessFromUnitSets(List<KubernetesUnitSetSnapshot> unitSets) {
        Integer clickHouseReady = readyReplicas(unitSets, "CLICKHOUSE");
        Integer keeperReady = readyReplicas(unitSets, "KEEPER");
        return new KubernetesReadinessSnapshot(clickHouseReady != null && keeperReady != null, clickHouseReady, keeperReady);
    }

    private Integer readyReplicas(List<KubernetesUnitSetSnapshot> unitSets, String component) {
        return unitSets.stream()
                .filter(unitSet -> component.equals(unitSet.component()))
                .map(KubernetesUnitSetSnapshot::readyReplicas)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private KubernetesUnitSetSnapshot toUnitSetSnapshot(KubernetesResourceRef ref, GenericKubernetesResource resource) {
        if (resource == null) {
            return null;
        }
        Integer desiredReplicas = integerValue(resource.get("spec", "units"));
        Integer readyReplicas = integerValue(resource.get("status", "readyUnits"));
        String observedStatus = stringValue(firstNonNull(
                resource.get("status", "phase"),
                resource.get("status", "status"),
                resource.get("status", "observedStatus")));
        ResourceReadinessStatus readinessStatus = resourceReadinessStatus(desiredReplicas, readyReplicas);
        ReadinessReasonCode reasonCode = resourceReasonCode(readinessStatus);
        return new KubernetesUnitSetSnapshot(
                normalizeComponent(componentFrom(ref.component(), resource)),
                metadata(resource).getName(),
                metadata(resource).getNamespace() == null ? ref.namespace() : metadata(resource).getNamespace(),
                desiredReplicas,
                readyReplicas,
                readinessStatus,
                observedStatus,
                reasonCode);
    }

    private List<GenericKubernetesResource> discoverUnits(KubernetesClusterRef cluster, Set<String> unitSetNames) {
        List<GenericKubernetesResource> labeled = resourceClient().listGeneric(
                DEFAULT_CUSTOM_RESOURCE_API_VERSION,
                UNIT_KIND,
                cluster.namespace(),
                clusterSelector(cluster));
        Map<String, GenericKubernetesResource> result = byName(labeled);
        resourceClient().listGeneric(DEFAULT_CUSTOM_RESOURCE_API_VERSION, UNIT_KIND, cluster.namespace(), Map.of()).stream()
                .filter(unit -> ownerName(unit, UNITSET_KIND).filter(unitSetNames::contains).isPresent())
                .forEach(unit -> result.putIfAbsent(metadata(unit).getName(), unit));
        return new ArrayList<>(result.values());
    }

    private List<Pod> discoverPods(KubernetesClusterRef cluster, Map<String, String> unitComponents) {
        List<Pod> labeled = resourceClient().listPods(cluster.namespace(), clusterSelector(cluster));
        Map<String, Pod> result = podByName(labeled);
        resourceClient().listPods(cluster.namespace(), Map.of()).stream()
                .filter(pod -> ownerName(pod, UNIT_KIND).filter(unitComponents::containsKey).isPresent())
                .forEach(pod -> result.putIfAbsent(metadata(pod).getName(), pod));
        return new ArrayList<>(result.values());
    }

    private List<Service> discoverServices(KubernetesClusterRef cluster, Map<String, String> unitSetComponents) {
        List<Service> labeled = resourceClient().listServices(cluster.namespace(), clusterSelector(cluster));
        Map<String, Service> result = serviceByName(labeled);
        resourceClient().listServices(cluster.namespace(), Map.of()).stream()
                .filter(service -> ownerName(service, UNITSET_KIND).filter(unitSetComponents::containsKey).isPresent())
                .forEach(service -> result.putIfAbsent(metadata(service).getName(), service));
        return new ArrayList<>(result.values());
    }

    private List<GenericKubernetesResource> discoverPodTemplates(
            KubernetesClusterRef cluster,
            Map<String, String> unitSetComponents) {
        List<GenericKubernetesResource> labeled = resourceClient().listGeneric(
                DEFAULT_CORE_API_VERSION,
                POD_TEMPLATE_KIND,
                cluster.namespace(),
                clusterSelector(cluster));
        Map<String, GenericKubernetesResource> result = byName(labeled);
        resourceClient().listGeneric(DEFAULT_CORE_API_VERSION, POD_TEMPLATE_KIND, cluster.namespace(), Map.of()).stream()
                .filter(template -> ownerName(template, UNITSET_KIND).filter(unitSetComponents::containsKey).isPresent())
                .forEach(template -> result.putIfAbsent(metadata(template).getName(), template));
        return new ArrayList<>(result.values());
    }

    private PvcDiscoveryResult discoverPvcs(
            KubernetesClusterRef cluster,
            List<KubernetesUnitSnapshot> units,
            Map<String, String> unitComponents) {
        List<PersistentVolumeClaim> labeled = resourceClient().listPersistentVolumeClaims(cluster.namespace(), clusterSelector(cluster));
        Map<String, String> deterministicPvcComponents = deterministicPvcComponents(units, unitComponents);
        Map<String, KubernetesPvcSnapshot> attributed = new LinkedHashMap<>();
        for (PersistentVolumeClaim pvc : labeled) {
            String component = normalizeComponent(label(pvc, KubernetesLabels.COMPONENT));
            if (component != null) {
                attributed.put(metadata(pvc).getName(), toPvcSnapshot(pvc, component));
            }
        }
        int unattributed = 0;
        for (PersistentVolumeClaim pvc : resourceClient().listPersistentVolumeClaims(cluster.namespace(), Map.of())) {
            String pvcName = metadata(pvc).getName();
            if (attributed.containsKey(pvcName)) {
                continue;
            }
            String component = deterministicPvcComponents.get(pvcName);
            if (component == null) {
                unattributed++;
            } else {
                attributed.put(pvcName, toPvcSnapshot(pvc, component));
            }
        }
        return new PvcDiscoveryResult(new ArrayList<>(attributed.values()), unattributed);
    }

    private Set<ResourceObjectKey> relatedObjects(KubernetesClusterRef cluster, List<KubernetesResourceRef> topLevelResourceRefs) {
        Set<ResourceObjectKey> objects = new HashSet<>();
        topLevelResourceRefs.forEach(ref -> objects.add(new ResourceObjectKey(ref.kind(), ref.name())));
        KubernetesClusterResourcesSnapshot resources = readResources(cluster, topLevelResourceRefs);
        resources.unitSets().forEach(unitSet -> objects.add(new ResourceObjectKey(UNITSET_KIND, unitSet.name())));
        resources.units().forEach(unit -> objects.add(new ResourceObjectKey(UNIT_KIND, unit.name())));
        resources.pods().forEach(pod -> objects.add(new ResourceObjectKey("Pod", pod.name())));
        resources.services().forEach(service -> objects.add(new ResourceObjectKey("Service", service.name())));
        resources.pvcs().forEach(pvc -> objects.add(new ResourceObjectKey("PersistentVolumeClaim", pvc.name())));
        resources.podTemplates().forEach(template -> objects.add(new ResourceObjectKey(POD_TEMPLATE_KIND, template.name())));
        return objects;
    }

    private KubernetesUnitSnapshot toUnitSnapshot(GenericKubernetesResource unit, Map<String, String> unitSetComponents) {
        String component = normalizeComponent(label(unit, KubernetesLabels.COMPONENT));
        if (component == null) {
            component = ownerName(unit, UNITSET_KIND).map(unitSetComponents::get).orElse(null);
        }
        if (component == null) {
            return null;
        }
        Boolean ready = booleanValue(firstNonNull(unit.get("status", "ready"), unit.get("status", "readyStatus")));
        String observedStatus = stringValue(firstNonNull(
                unit.get("status", "phase"),
                unit.get("status", "status"),
                unit.get("status", "observedStatus")));
        ResourceReadinessStatus readinessStatus = ready == null
                ? ResourceReadinessStatus.UNKNOWN
                : ready ? ResourceReadinessStatus.READY : ResourceReadinessStatus.NOT_READY;
        return new KubernetesUnitSnapshot(
                component,
                metadata(unit).getName(),
                metadata(unit).getNamespace(),
                stringValue(unit.get("status", "podName")),
                readinessStatus,
                observedStatus,
                resourceReasonCode(readinessStatus));
    }

    private KubernetesPodSnapshot toPodSnapshot(Pod pod, Map<String, String> unitComponents) {
        String component = normalizeComponent(label(pod, KubernetesLabels.COMPONENT));
        if (component == null) {
            component = ownerName(pod, UNIT_KIND).map(unitComponents::get).orElse(null);
        }
        if (component == null || pod.getStatus() == null) {
            return null;
        }
        boolean ready = pod.getStatus().getContainerStatuses() != null
                && !pod.getStatus().getContainerStatuses().isEmpty()
                && pod.getStatus().getContainerStatuses().stream().allMatch(ContainerStatus::getReady);
        int restartCount = pod.getStatus().getContainerStatuses() == null
                ? 0
                : pod.getStatus().getContainerStatuses().stream()
                        .map(ContainerStatus::getRestartCount)
                        .filter(Objects::nonNull)
                        .mapToInt(Integer::intValue)
                        .sum();
        String clusterId = clusterIdFromLabels(pod);
        return new KubernetesPodSnapshot(
                component,
                metadata(pod).getName(),
                metadata(pod).getNamespace(),
                pod.getStatus().getPhase(),
                ready,
                restartCount,
                pod.getSpec() == null ? null : pod.getSpec().getNodeName(),
                ready ? ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY : ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY,
                metadata(pod).getUid(),
                metadata(pod).getDeletionTimestamp() != null && !metadata(pod).getDeletionTimestamp().isBlank(),
                clusterId != null && isOwnedByControlPlane(pod, clusterId));
    }

    private String clusterIdFromLabels(io.fabric8.kubernetes.api.model.HasMetadata resource) {
        ObjectMeta metadata = metadata(resource);
        Map<String, String> labels = metadata.getLabels() == null ? Map.of() : metadata.getLabels();
        return labels.get(KubernetesLabels.CLUSTER_ID);
    }

    private KubernetesServiceSnapshot toServiceSnapshot(Service service, Map<String, String> unitSetComponents) {
        String component = normalizeComponent(label(service, KubernetesLabels.COMPONENT));
        if (component == null) {
            component = ownerName(service, UNITSET_KIND).map(unitSetComponents::get).orElse(null);
        }
        if (component == null || service.getSpec() == null) {
            return null;
        }
        List<KubernetesServicePortSnapshot> ports = service.getSpec().getPorts() == null
                ? List.of()
                : service.getSpec().getPorts().stream()
                        .map(this::toServicePortSnapshot)
                        .toList();
        return new KubernetesServiceSnapshot(
                component,
                metadata(service).getName(),
                metadata(service).getNamespace(),
                service.getSpec().getType(),
                ports,
                service.getSpec().getClusterIP());
    }

    private KubernetesPodTemplateSnapshot toPodTemplateSnapshot(
            GenericKubernetesResource template,
            Map<String, String> unitSetComponents) {
        String component = normalizeComponent(label(template, KubernetesLabels.COMPONENT));
        if (component == null) {
            component = ownerName(template, UNITSET_KIND).map(unitSetComponents::get).orElse(null);
        }
        if (component == null) {
            return null;
        }
        return new KubernetesPodTemplateSnapshot(
                component,
                metadata(template).getName(),
                metadata(template).getNamespace());
    }

    private KubernetesServicePortSnapshot toServicePortSnapshot(ServicePort port) {
        return new KubernetesServicePortSnapshot(port.getName(), port.getPort() == null ? 0 : port.getPort(), port.getProtocol());
    }

    private KubernetesPvcSnapshot toPvcSnapshot(PersistentVolumeClaim pvc, String component) {
        Quantity capacity = pvc.getStatus() == null || pvc.getStatus().getCapacity() == null
                ? null
                : pvc.getStatus().getCapacity().get("storage");
        return new KubernetesPvcSnapshot(
                component,
                metadata(pvc).getName(),
                metadata(pvc).getNamespace(),
                pvc.getStatus() == null ? null : pvc.getStatus().getPhase(),
                capacity == null ? null : capacity.getAmount() + nullToEmpty(capacity.getFormat()),
                pvc.getSpec() == null ? null : pvc.getSpec().getStorageClassName(),
                pvc.getSpec() == null ? null : pvc.getSpec().getVolumeName());
    }

    private KubernetesEventSnapshot toEventSnapshot(Event event) {
        String message = truncate(ExternalExceptionSanitizer.sanitize(event.getMessage()));
        return new KubernetesEventSnapshot(
                event.getType(),
                event.getReason(),
                message,
                event.getInvolvedObject() == null ? null : event.getInvolvedObject().getKind(),
                event.getInvolvedObject() == null ? null : event.getInvolvedObject().getName(),
                firstSeenAt(event),
                lastSeenAt(event),
                eventCount(event));
    }

    private int compareEventLastSeenDescNullLast(KubernetesEventSnapshot left, KubernetesEventSnapshot right) {
        if (left.lastSeenAt() == null && right.lastSeenAt() == null) {
            return 0;
        }
        if (left.lastSeenAt() == null) {
            return 1;
        }
        if (right.lastSeenAt() == null) {
            return -1;
        }
        return right.lastSeenAt().compareTo(left.lastSeenAt());
    }

    private LocalDateTime firstSeenAt(Event event) {
        return firstNonNullTimestamp(event.getFirstTimestamp(), creationTimestamp(event));
    }

    private LocalDateTime lastSeenAt(Event event) {
        String eventTime = event.getEventTime() == null ? null : event.getEventTime().getTime();
        String seriesLastObserved = event.getSeries() == null || event.getSeries().getLastObservedTime() == null
                ? null
                : event.getSeries().getLastObservedTime().getTime();
        return firstNonNullTimestamp(event.getLastTimestamp(), eventTime, seriesLastObserved, creationTimestamp(event));
    }

    private Integer eventCount(Event event) {
        if (event.getCount() != null) {
            return event.getCount();
        }
        return event.getSeries() == null ? null : event.getSeries().getCount();
    }

    private LocalDateTime firstNonNullTimestamp(String... values) {
        for (String value : values) {
            LocalDateTime timestamp = parseTimestamp(value);
            if (timestamp != null) {
                return timestamp;
            }
        }
        return null;
    }

    private LocalDateTime parseTimestamp(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
        } catch (RuntimeException ignored) {
            try {
                return LocalDateTime.parse(value.replace("Z", ""));
            } catch (RuntimeException ignoredAgain) {
                return null;
            }
        }
    }

    private String creationTimestamp(Event event) {
        return event.getMetadata() == null ? null : event.getMetadata().getCreationTimestamp();
    }

    private Map<String, String> unitSetComponents(
            List<KubernetesResourceRef> refs,
            List<KubernetesUnitSetSnapshot> unitSets) {
        Map<String, String> components = new LinkedHashMap<>();
        refs.stream()
                .filter(Fabric8KubernetesAdapter::isUnitSetRef)
                .forEach(ref -> components.put(ref.name(), normalizeComponent(ref.component())));
        unitSets.forEach(unitSet -> components.put(unitSet.name(), unitSet.component()));
        return components;
    }

    private Map<String, String> deterministicPvcComponents(
            List<KubernetesUnitSnapshot> units,
            Map<String, String> unitComponents) {
        Map<String, String> result = new HashMap<>();
        for (KubernetesUnitSnapshot unit : units) {
            String component = unitComponents.get(unit.name());
            if (component != null) {
                result.put(unit.name() + "-data", component);
            }
        }
        return result;
    }

    private Map<String, String> clusterSelector(KubernetesClusterRef cluster) {
        return Map.of(
                KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE,
                KubernetesLabels.CLUSTER_ID, cluster.id());
    }

    private <T extends io.fabric8.kubernetes.api.model.HasMetadata> Map<String, T> byName(List<T> resources) {
        Map<String, T> result = new LinkedHashMap<>();
        resources.forEach(resource -> result.put(metadata(resource).getName(), resource));
        return result;
    }

    private Map<String, Pod> podByName(List<Pod> pods) {
        return byName(pods);
    }

    private Map<String, Service> serviceByName(List<Service> services) {
        return byName(services);
    }

    private ResourceReadinessStatus resourceReadinessStatus(Integer desiredReplicas, Integer readyReplicas) {
        if (desiredReplicas == null || readyReplicas == null) {
            return ResourceReadinessStatus.UNKNOWN;
        }
        return desiredReplicas.equals(readyReplicas) ? ResourceReadinessStatus.READY : ResourceReadinessStatus.NOT_READY;
    }

    private ReadinessReasonCode resourceReasonCode(ResourceReadinessStatus status) {
        return switch (status) {
            case READY -> ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY;
            case NOT_READY -> ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY;
            case UNKNOWN -> ReadinessReasonCode.K8S_STATUS_UNREADABLE;
        };
    }

    private String componentFrom(String refComponent, GenericKubernetesResource resource) {
        String labeledComponent = label(resource, KubernetesLabels.COMPONENT);
        return labeledComponent == null ? refComponent : labeledComponent;
    }

    private String normalizeComponent(String sourceValue) {
        if (sourceValue == null || sourceValue.isBlank()) {
            return null;
        }
        return switch (sourceValue.toLowerCase(java.util.Locale.ROOT)) {
            case "clickhouse" -> "CLICKHOUSE";
            case "keeper" -> "KEEPER";
            case "cluster" -> "CLUSTER";
            default -> null;
        };
    }

    private String label(io.fabric8.kubernetes.api.model.HasMetadata resource, String key) {
        ObjectMeta metadata = metadata(resource);
        return metadata.getLabels() == null ? null : metadata.getLabels().get(key);
    }

    private ObjectMeta metadata(io.fabric8.kubernetes.api.model.HasMetadata resource) {
        return resource.getMetadata() == null ? new ObjectMeta() : resource.getMetadata();
    }

    private java.util.Optional<String> ownerName(io.fabric8.kubernetes.api.model.HasMetadata resource, String kind) {
        List<OwnerReference> owners = metadata(resource).getOwnerReferences();
        if (owners == null) {
            return java.util.Optional.empty();
        }
        return owners.stream()
                .filter(owner -> kind.equals(owner.getKind()))
                .map(OwnerReference::getName)
                .filter(Objects::nonNull)
                .findFirst();
    }

    private Integer integerValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.valueOf(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.valueOf(text);
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private ResourceObjectKey involvedObjectKey(Event event) {
        if (event.getInvolvedObject() == null) {
            return new ResourceObjectKey(null, null);
        }
        return new ResourceObjectKey(event.getInvolvedObject().getKind(), event.getInvolvedObject().getName());
    }

    private String truncate(String value) {
        if (value == null || value.length() <= EVENT_MESSAGE_LIMIT) {
            return value;
        }
        return value.substring(0, EVENT_MESSAGE_LIMIT);
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private int toMillis(java.time.Duration duration) {
        return Math.toIntExact(duration.toMillis());
    }

    private record ResourceObjectKey(String kind, String name) {
    }

    private record PvcDiscoveryResult(List<KubernetesPvcSnapshot> pvcs, int unattributedCount) {
    }

    private record UnitSetListKey(String apiVersion, String namespace) {
    }
}
