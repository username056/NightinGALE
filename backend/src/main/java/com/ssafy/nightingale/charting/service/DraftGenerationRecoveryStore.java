package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.GenerationOutcome;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/** DB가 회수 상한·실행 선점을 보관한다. 상한 도달 건은 LIMIT 적용 전에 제외한다. */
@Component
@RequiredArgsConstructor
public class DraftGenerationRecoveryStore {
  private final NamedParameterJdbcTemplate jdbc;
  private final ChartingProperties properties;

  /** 두 종류 후보를 예정 시각으로 합쳐 한 종류의 대량 실패가 다른 종류를 굶기지 않게 한다. */
  public List<Candidate> candidates(Instant now, int limit) {
    var recovery = properties.draftGeneration().recovery();
    return jdbc.query(
        """
        SELECT id, kind FROM (
          SELECT c.id, 'GENERATE' AS kind,
                 COALESCE(c.next_generation_at, c.created_at + (:grace * interval '1 millisecond')) AS due
            FROM capture c
           WHERE c.created_at <= :before AND c.created_at > :since
             AND c.generation_attempt < :captureMax
             AND (c.next_generation_at IS NULL OR c.next_generation_at <= :now)
             AND NOT EXISTS (SELECT 1 FROM draft d WHERE d.capture_id = c.id)
          UNION ALL
          SELECT d.id, 'REGENERATE' AS kind, d.next_generation_at AS due
            FROM draft d
           WHERE d.status = 'DRAFT' AND d.patient_match_status = 'MATCHED'
             AND d.generation_outcome IN (:retryableOutcomes)
             AND d.generation_attempt < :draftMax AND d.next_generation_at <= :now
             AND NOT EXISTS (SELECT 1 FROM draft_field f WHERE f.draft_id = d.id
                              AND f.initial_value IS NOT NULL AND btrim(f.initial_value) <> '')
        ) candidates ORDER BY due, id, kind LIMIT :limit
        """,
        Map.of(
            "now",
            Timestamp.from(now),
            "before",
            Timestamp.from(now.minus(recovery.grace())),
            "since",
            Timestamp.from(now.minus(recovery.window())),
            "grace",
            recovery.grace().toMillis(),
            "captureMax",
            recovery.maxAttempts(),
            "draftMax",
            properties.draftGeneration().regeneration().maxAttempts(),
            "retryableOutcomes",
            GenerationOutcome.retryableNames(),
            "limit",
            limit),
        (rs, row) ->
            new Candidate(rs.getObject("id", UUID.class), Kind.valueOf(rs.getString("kind"))));
  }

  /** 실제 실행 직전에 선점·횟수 증가. 큐 거절·중복 제출은 횟수를 소모하지 않는다. */
  public Optional<Integer> claimCapture(UUID id, Instant now) {
    var settings = properties.draftGeneration().recovery();
    List<Integer> attempts =
        jdbc.query(
            """
        UPDATE capture c SET generation_attempt = generation_attempt + 1, next_generation_at = :lease
         WHERE id = :id AND generation_attempt < :max
           AND (next_generation_at IS NULL OR next_generation_at <= :now)
           AND NOT EXISTS (SELECT 1 FROM draft d WHERE d.capture_id = c.id)
        RETURNING generation_attempt
        """,
            Map.of(
                "id",
                id,
                "max",
                settings.maxAttempts(),
                "now",
                Timestamp.from(now),
                "lease",
                Timestamp.from(now.plus(settings.grace()))),
            (rs, row) -> rs.getInt(1));
    return attempts.stream().findFirst();
  }

  /** 실행 중 환자 변경으로 재제출된 요청이 아직 due인지 확인한다. 모든 시각은 앱이 전달한 now 기준. */
  public boolean regenerationDue(UUID id, Instant now) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
        SELECT EXISTS (
          SELECT 1 FROM draft d WHERE d.id = :id
           AND d.status = 'DRAFT' AND d.patient_match_status = 'MATCHED'
           AND d.generation_outcome IN (:retryableOutcomes)
           AND d.generation_attempt < :max AND d.next_generation_at <= :now
           AND NOT EXISTS (SELECT 1 FROM draft_field f WHERE f.draft_id = d.id
                            AND f.initial_value IS NOT NULL AND btrim(f.initial_value) <> '')
        )
        """,
            Map.of(
                "id",
                id,
                "now",
                Timestamp.from(now),
                "retryableOutcomes",
                GenerationOutcome.retryableNames(),
                "max",
                properties.draftGeneration().regeneration().maxAttempts()),
            Boolean.class));
  }

  /** 저장 예외면 잠깐 뒤 재시도. 이전 실행이 새 선점을 건드리지 않게 한다. */
  public void failedCapture(UUID id, int attempt, Instant now) {
    jdbc.update(
        """
        UPDATE capture SET next_generation_at = :next WHERE id = :id AND generation_attempt = :attempt
        """,
        Map.of(
            "id",
            id,
            "attempt",
            attempt,
            "next",
            Timestamp.from(now.plus(properties.draftGeneration().regeneration().retryDelay()))));
  }

  public enum Kind {
    GENERATE,
    REGENERATE
  }

  public record Candidate(UUID id, Kind kind) {}
}
