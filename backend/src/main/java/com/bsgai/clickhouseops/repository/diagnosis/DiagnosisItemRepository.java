package com.bsgai.clickhouseops.repository.diagnosis;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.repository.support.JdbcJson;
import com.bsgai.clickhouseops.repository.support.JdbcValues;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.repository.support.RepositorySensitiveDataGuard;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class DiagnosisItemRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<DiagnosisItem> itemRowMapper;

    public DiagnosisItemRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.itemRowMapper = this::mapItem;
    }

    @Transactional
    public void insert(DiagnosisItem item) {
        insertAll(List.of(item));
    }

    @Transactional
    public void insertAll(List<DiagnosisItem> items) {
        if (items.isEmpty()) {
            return;
        }
        String diagnosisId = items.getFirst().diagnosisId();
        if (items.stream().anyMatch(item -> !diagnosisId.equals(item.diagnosisId()))) {
            throw new IllegalArgumentException("All diagnosis items must belong to the same diagnosis");
        }
        lockExistingRun(diagnosisId);
        for (DiagnosisItem item : items) {
            insertUnlocked(item);
        }
    }

    public List<DiagnosisItem> findByDiagnosisId(String diagnosisId) {
        return jdbcTemplate.query(
                """
                select id, diagnosis_id, seq, layer, check_key, status, source,
                       reason_code, evidence_json, created_at
                from diagnosis_items
                where diagnosis_id = :diagnosisId
                order by seq asc
                """,
                Map.of("diagnosisId", diagnosisId),
                itemRowMapper);
    }

    private void insertUnlocked(DiagnosisItem item) {
        RepositorySensitiveDataGuard.rejectJson("evidence_json", item.evidenceJson());
        jdbcTemplate.update(
                """
                insert into diagnosis_items (
                    id, diagnosis_id, seq, layer, check_key, status, source,
                    reason_code, evidence_json, created_at
                ) values (
                    :id, :diagnosisId, :seq, :layer, :checkKey, :status, :source,
                    :reasonCode, :evidenceJson, :createdAt
                )
                """,
                new MapSqlParameterSource()
                        .addValue("id", item.id())
                        .addValue("diagnosisId", item.diagnosisId())
                        .addValue("seq", item.seq())
                        .addValue("layer", item.layer().name())
                        .addValue("checkKey", item.checkKey())
                        .addValue("status", item.status().name())
                        .addValue("source", item.source().name())
                        .addValue("reasonCode", item.reasonCode())
                        .addValue("evidenceJson", nullableJson("evidence_json", item.evidenceJson()))
                        .addValue("createdAt", item.createdAt()));
    }

    private void lockExistingRun(String diagnosisId) {
        List<String> runIds = jdbcTemplate.query(
                """
                select id
                from diagnosis_runs
                where id = :diagnosisId
                for update
                """,
                Map.of("diagnosisId", diagnosisId),
                (resultSet, rowNumber) -> resultSet.getString("id"));
        if (runIds.isEmpty()) {
            throw new RepositoryIntegrityException("Diagnosis run does not exist: " + diagnosisId);
        }
    }

    private String nullableJson(String columnName, JsonNode value) {
        return value == null ? null : JdbcJson.write(objectMapper, columnName, value);
    }

    private DiagnosisItem mapItem(ResultSet resultSet, int rowNumber) throws SQLException {
        return new DiagnosisItem(
                resultSet.getString("id"),
                resultSet.getString("diagnosis_id"),
                resultSet.getInt("seq"),
                DiagnosisItemLayer.valueOf(resultSet.getString("layer")),
                resultSet.getString("check_key"),
                DiagnosisItemStatus.valueOf(resultSet.getString("status")),
                DiagnosisItemSource.valueOf(resultSet.getString("source")),
                resultSet.getString("reason_code"),
                JdbcJson.read(objectMapper, "evidence_json", resultSet.getString("evidence_json")),
                JdbcValues.localDateTime(resultSet, "created_at"));
    }
}
