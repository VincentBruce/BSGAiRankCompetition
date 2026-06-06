package com.bsgai.clickhouseops.repository.cluster;

import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ClusterRepository {

    private static final RowMapper<Cluster> CLUSTER_ROW_MAPPER = ClusterRepository::mapCluster;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ClusterRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(Cluster cluster) {
        jdbcTemplate.update(
                """
                insert into clusters (
                    id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                    ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                    lifecycle_phase, created_at, updated_at, deleted_at
                ) values (
                    :id, :name, :namespace, :chVersion, :chReplicas, :keeperReplicas,
                    :chCpu, :chMemory, :chDiskSize, :storageClass, :monitoringEnabled,
                    :lifecyclePhase, :createdAt, :updatedAt, :deletedAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", cluster.id())
                        .addValue("name", cluster.name())
                        .addValue("namespace", cluster.namespace())
                        .addValue("chVersion", cluster.chVersion())
                        .addValue("chReplicas", cluster.chReplicas())
                        .addValue("keeperReplicas", cluster.keeperReplicas())
                        .addValue("chCpu", cluster.chCpu())
                        .addValue("chMemory", cluster.chMemory())
                        .addValue("chDiskSize", cluster.chDiskSize())
                        .addValue("storageClass", cluster.storageClass())
                        .addValue("monitoringEnabled", cluster.monitoringEnabled())
                        .addValue("lifecyclePhase", cluster.lifecyclePhase().name())
                        .addValue("createdAt", cluster.createdAt())
                        .addValue("updatedAt", cluster.updatedAt())
                        .addValue("deletedAt", cluster.deletedAt()));
    }

    public Optional<Cluster> findById(String id) {
        return single(jdbcTemplate.query(
                """
                select id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                       ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                       lifecycle_phase, created_at, updated_at, deleted_at
                from clusters
                where id = :id
                """,
                Map.of("id", id),
                CLUSTER_ROW_MAPPER));
    }

    public Optional<Cluster> findActiveById(String id) {
        return single(jdbcTemplate.query(
                """
                select id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                       ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                       lifecycle_phase, created_at, updated_at, deleted_at
                from clusters
                where id = :id
                  and deleted_at is null
                """,
                Map.of("id", id),
                CLUSTER_ROW_MAPPER));
    }

    public Optional<Cluster> findActiveByName(String namespace, String name) {
        return single(jdbcTemplate.query(
                """
                select id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                       ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                       lifecycle_phase, created_at, updated_at, deleted_at
                from clusters
                where namespace = :namespace
                  and name = :name
                  and deleted_at is null
                """,
                Map.of("namespace", namespace, "name", name),
                CLUSTER_ROW_MAPPER));
    }

    public Map<String, Cluster> findByIds(List<String> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Cluster> clusters = jdbcTemplate.query(
                """
                select id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                       ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                       lifecycle_phase, created_at, updated_at, deleted_at
                from clusters
                where id in (:ids)
                """,
                Map.of("ids", ids),
                CLUSTER_ROW_MAPPER);
        Map<String, Cluster> result = new java.util.LinkedHashMap<>();
        clusters.forEach(cluster -> result.put(cluster.id(), cluster));
        return result;
    }

    public ClusterPage findActivePage(String keyword, ClusterLifecyclePhase phase, int page, int size) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("limit", size)
                .addValue("offset", (page - 1) * size);
        String whereClause = activePageWhereClause(keyword, phase, parameters);
        List<Cluster> items = jdbcTemplate.query(
                """
                select id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                       ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                       lifecycle_phase, created_at, updated_at, deleted_at
                from clusters
                %s
                order by created_at desc, id
                limit :limit offset :offset
                """.formatted(whereClause),
                parameters,
                CLUSTER_ROW_MAPPER);
        Long total = jdbcTemplate.queryForObject(
                """
                select count(*)
                from clusters
                %s
                """.formatted(whereClause),
                parameters,
                Long.class);
        return new ClusterPage(items, total == null ? 0 : total);
    }

    public List<Cluster> findByLifecycle(ClusterLifecyclePhase lifecyclePhase) {
        return jdbcTemplate.query(
                """
                select id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                       ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                       lifecycle_phase, created_at, updated_at, deleted_at
                from clusters
                where lifecycle_phase = :lifecyclePhase
                  and deleted_at is null
                order by created_at, id
                """,
                Map.of("lifecyclePhase", lifecyclePhase.name()),
                CLUSTER_ROW_MAPPER);
    }

    @Transactional
    public boolean updateLifecycle(
            String id,
            ClusterLifecyclePhase expectedPhase,
            ClusterLifecyclePhase targetPhase,
            LocalDateTime updatedAt) {
        int updatedRows = jdbcTemplate.update(
                """
                update clusters
                set lifecycle_phase = :targetPhase,
                    updated_at = :updatedAt
                where id = :id
                  and lifecycle_phase = :expectedPhase
                  and deleted_at is null
                """,
                Map.of(
                        "id", id,
                        "expectedPhase", expectedPhase.name(),
                        "targetPhase", targetPhase.name(),
                        "updatedAt", updatedAt));
        return updatedRows == 1;
    }

    @Transactional
    public boolean markClickHouseReplicas(
            String id,
            ClusterLifecyclePhase expectedPhase,
            int expectedReplicas,
            int targetReplicas,
            LocalDateTime updatedAt) {
        int updatedRows = jdbcTemplate.update(
                """
                update clusters
                set ch_replicas = :targetReplicas,
                    updated_at = :updatedAt
                where id = :id
                  and lifecycle_phase = :expectedPhase
                  and ch_replicas = :expectedReplicas
                  and deleted_at is null
                """,
                Map.of(
                        "id", id,
                        "expectedPhase", expectedPhase.name(),
                        "expectedReplicas", expectedReplicas,
                        "targetReplicas", targetReplicas,
                        "updatedAt", updatedAt));
        return updatedRows == 1;
    }

    @Transactional
    public boolean softDelete(String id, LocalDateTime deletedAt) {
        return softDelete(id, null, deletedAt);
    }

    @Transactional
    public boolean softDelete(String id, ClusterLifecyclePhase expectedPhase, LocalDateTime deletedAt) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("lifecyclePhase", ClusterLifecyclePhase.DELETED.name())
                .addValue("expectedPhase", expectedPhase == null ? null : expectedPhase.name())
                .addValue("deletedAt", deletedAt);
        int updatedRows = jdbcTemplate.update(
                """
                update clusters
                set lifecycle_phase = :lifecyclePhase,
                    deleted_at = :deletedAt,
                    updated_at = :deletedAt
                where id = :id
                  and deleted_at is null
                  and (:expectedPhase is null or lifecycle_phase = :expectedPhase)
                """,
                parameters);
        return updatedRows == 1;
    }

    private String activePageWhereClause(
            String keyword,
            ClusterLifecyclePhase phase,
            MapSqlParameterSource parameters) {
        StringBuilder where = new StringBuilder("where deleted_at is null");
        if (keyword != null && !keyword.isBlank()) {
            where.append(" and (name like :keyword or namespace like :keyword)");
            parameters.addValue("keyword", "%" + keyword.trim() + "%");
        }
        if (phase != null) {
            where.append(" and lifecycle_phase = :phase");
            parameters.addValue("phase", phase.name());
        }
        return where.toString();
    }

    private static Optional<Cluster> single(List<Cluster> clusters) {
        return clusters.stream().findFirst();
    }

    private static Cluster mapCluster(ResultSet resultSet, int rowNumber) throws SQLException {
        return new Cluster(
                resultSet.getString("id"),
                resultSet.getString("name"),
                resultSet.getString("namespace"),
                resultSet.getString("ch_version"),
                resultSet.getInt("ch_replicas"),
                resultSet.getInt("keeper_replicas"),
                resultSet.getString("ch_cpu"),
                resultSet.getString("ch_memory"),
                resultSet.getString("ch_disk_size"),
                resultSet.getString("storage_class"),
                resultSet.getBoolean("monitoring_enabled"),
                ClusterLifecyclePhase.valueOf(resultSet.getString("lifecycle_phase")),
                JdbcValues.localDateTime(resultSet, "created_at"),
                JdbcValues.localDateTime(resultSet, "updated_at"),
                JdbcValues.nullableLocalDateTime(resultSet, "deleted_at"));
    }
}
