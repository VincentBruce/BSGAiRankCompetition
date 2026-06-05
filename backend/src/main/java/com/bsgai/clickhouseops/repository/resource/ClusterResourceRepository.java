package com.bsgai.clickhouseops.repository.resource;

import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ClusterResourceRepository {

    private static final RowMapper<ClusterResource> RESOURCE_ROW_MAPPER = ClusterResourceRepository::mapResource;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ClusterResourceRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void insert(ClusterResource resource) {
        lockExistingActiveCluster(resource.clusterId());
        jdbcTemplate.update(
                """
                insert into cluster_resources (
                    id, cluster_id, kind, api_version, name, namespace, component, created_at
                ) values (
                    :id, :clusterId, :kind, :apiVersion, :name, :namespace, :component, :createdAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", resource.id())
                        .addValue("clusterId", resource.clusterId())
                        .addValue("kind", resource.kind())
                        .addValue("apiVersion", resource.apiVersion())
                        .addValue("name", resource.name())
                        .addValue("namespace", resource.namespace())
                        .addValue("component", componentValue(resource.component()))
                        .addValue("createdAt", resource.createdAt()));
    }

    public List<ClusterResource> findByClusterId(String clusterId) {
        return jdbcTemplate.query(
                """
                select id, cluster_id, kind, api_version, name, namespace, component, created_at
                from cluster_resources
                where cluster_id = :clusterId
                order by created_at, id
                """,
                Map.of("clusterId", clusterId),
                RESOURCE_ROW_MAPPER);
    }

    public Map<String, List<ClusterResource>> findByClusterIds(List<String> clusterIds) {
        if (clusterIds.isEmpty()) {
            return Map.of();
        }
        List<ClusterResource> resources = jdbcTemplate.query(
                """
                select id, cluster_id, kind, api_version, name, namespace, component, created_at
                from cluster_resources
                where cluster_id in (:clusterIds)
                order by cluster_id, created_at, id
                """,
                Map.of("clusterIds", clusterIds),
                RESOURCE_ROW_MAPPER);
        Map<String, List<ClusterResource>> grouped = resources.stream()
                .collect(Collectors.groupingBy(ClusterResource::clusterId, LinkedHashMap::new, Collectors.toList()));
        Map<String, List<ClusterResource>> result = new LinkedHashMap<>();
        clusterIds.forEach(clusterId -> result.put(clusterId, grouped.getOrDefault(clusterId, List.of())));
        return result;
    }

    private void lockExistingActiveCluster(String clusterId) {
        List<String> deletedMarkers = jdbcTemplate.query(
                """
                select case when deleted_at is null then 'ACTIVE' else 'DELETED' end as deleted_marker
                from clusters
                where id = :clusterId
                for update
                """,
                Map.of("clusterId", clusterId),
                (resultSet, rowNumber) -> resultSet.getString("deleted_marker"));
        if (deletedMarkers.isEmpty()) {
            throw new RepositoryIntegrityException("Cluster does not exist: " + clusterId);
        }
        if ("DELETED".equals(deletedMarkers.getFirst())) {
            throw new RepositoryIntegrityException("Cluster has been deleted: " + clusterId);
        }
    }

    private static String componentValue(ClusterResourceComponent component) {
        return component == null ? null : component.databaseValue();
    }

    private static ClusterResource mapResource(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ClusterResource(
                resultSet.getString("id"),
                resultSet.getString("cluster_id"),
                resultSet.getString("kind"),
                resultSet.getString("api_version"),
                resultSet.getString("name"),
                resultSet.getString("namespace"),
                ClusterResourceComponent.fromDatabaseValue(resultSet.getString("component")),
                JdbcValues.localDateTime(resultSet, "created_at"));
    }
}
