package com.ssafy.nightingale.charting.send;

import com.ssafy.nightingale.charting.DraftStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 전송 상태의 조건부 UPDATE
 *
 * <ul>
 *   <li>여기서 쓰는 시각은 모두 DB {@code now()} 기준
 *   <li>선점은 갱신된 {@code send_attempt} 를 돌려주고, 그 값을 그 시도의 번호(fencing token)로 씀
 *   <li>전송 상태 변경은 사용자 편집용 {@code version} 을 올리지 않음(확정 후에는 편집이 막혀 있음)
 * </ul>
 */
@Component
@RequiredArgsConstructor
class DraftSendStore {

  private static final String LEASE_CUTOFF = "now() - (:leaseMillis * interval '1 millisecond')";

  private final NamedParameterJdbcTemplate jdbc;

  /** CONFIRMED → SENDING. 상한에 닿았으면 선점 안 함 */
  OptionalInt claimInitial(UUID draftId, int maxAttempts) {
    return claim(
        """
        UPDATE draft
           SET status = 'SENDING', sending_started_at = now(), next_send_at = NULL,
               send_attempt = send_attempt + 1, prepare_attempt = 0,
               next_prepare_at = NULL, updated_at = now()
         WHERE id = :id AND status = 'CONFIRMED' AND send_attempt < :max
           AND (next_prepare_at IS NULL OR next_prepare_at <= now())
        RETURNING send_attempt
        """,
        params(draftId).addValue("max", maxAttempts));
  }

  /** 결과가 반영된 재시도 대기 건. 불명 이력({@code send_uncertain})은 그대로 둠 */
  OptionalInt claimRetry(UUID draftId, int readAttempt, int maxAttempts) {
    return claim(
        """
        UPDATE draft
           SET sending_started_at = now(), next_send_at = NULL,
               send_attempt = send_attempt + 1, prepare_attempt = 0,
               next_prepare_at = NULL, updated_at = now()
         WHERE id = :id AND status = 'SENDING' AND send_attempt = :read AND send_attempt < :max
           AND next_send_at IS NOT NULL AND next_send_at <= now()
           AND (next_prepare_at IS NULL OR next_prepare_at <= now())
        RETURNING send_attempt
        """,
        params(draftId).addValue("read", readAttempt).addValue("max", maxAttempts));
  }

  /**
   * SEND_UNKNOWN → SENDING(간호사 다시 보내기). 상한을 보지 않음
   *
   * <ul>
   *   <li>요청 1번에 HTTP 1번 더. 이 시도가 재시도 가능 실패면 남은 상한 안에서만 이어짐(상한이면 바로 종료)
   *   <li>대기 요청을 지워 같은 요청으로 두 번 선점하지 않음
   * </ul>
   */
  OptionalInt claimManual(UUID draftId) {
    return claim(
        """
        UPDATE draft
           SET status = 'SENDING', sending_started_at = now(), next_send_at = NULL,
               send_attempt = send_attempt + 1, prepare_attempt = 0,
               next_prepare_at = NULL, resend_requested_at = NULL, updated_at = now()
         WHERE id = :id AND status = 'SEND_UNKNOWN' AND resend_requested_at IS NOT NULL
        RETURNING send_attempt
        """,
        params(draftId));
  }

  /** 결과가 반영되지 않은 채 lease 를 넘긴 SENDING. 이전 요청의 저장 여부를 모르므로 불명 이력을 남김 */
  OptionalInt claimStale(UUID draftId, int readAttempt, int maxAttempts, Duration lease) {
    return claim(
        """
        UPDATE draft
           SET send_uncertain = true, sending_started_at = now(),
               send_attempt = send_attempt + 1, prepare_attempt = 0,
               next_prepare_at = NULL, updated_at = now()
         WHERE id = :id AND status = 'SENDING' AND send_attempt = :read AND send_attempt < :max
           AND next_send_at IS NULL AND sending_started_at <= %s
           AND (next_prepare_at IS NULL OR next_prepare_at <= now())
        RETURNING send_attempt
        """
            .formatted(LEASE_CUTOFF),
        params(draftId)
            .addValue("read", readAttempt)
            .addValue("max", maxAttempts)
            .addValue("leaseMillis", lease.toMillis()));
  }

  /**
   * 저장 확인. 가장 강한 결과라 attempt 와 상관없이 SENDING·SEND_UNKNOWN 을 SENT 로 해소. 수동 복사 쪽(SEND_FAILED·COPIED)은
   * 건드리지 않음. 다시 보내기 대기 요청도 지움
   *
   * @return 바꿨으면 true
   */
  boolean markSent(UUID draftId, String recordId) {
    return jdbc.update(
            """
            UPDATE draft
               SET status = 'SENT', emr_record_id = :recordId, sent_at = now(),
                   next_send_at = NULL, next_prepare_at = NULL, resend_requested_at = NULL,
                   updated_at = now()
             WHERE id = :id AND status IN ('SENDING', 'SEND_UNKNOWN')
            """,
            params(draftId).addValue("recordId", recordId))
        == 1;
  }

  /**
   * 재시도 가능한 실패. 그 시도가 아직 최신일 때만 반영
   *
   * @return 반영했으면 true
   */
  boolean scheduleRetry(
      UUID draftId, int attempt, String error, boolean uncertain, Duration delay) {
    return jdbc.update(
            """
            UPDATE draft
               SET send_uncertain = send_uncertain OR :uncertain, send_error = :error,
                   next_send_at = now() + (:delayMillis * interval '1 millisecond'),
                   prepare_attempt = 0, next_prepare_at = NULL, updated_at = now()
             WHERE id = :id AND status = 'SENDING' AND send_attempt = :attempt
            """,
            params(draftId)
                .addValue("attempt", attempt)
                .addValue("error", error)
                .addValue("uncertain", uncertain)
                .addValue("delayMillis", delay.toMillis()))
        == 1;
  }

  /**
   * 더 보내지 않고 종료. 불명 이력이 한 번이라도 있으면 SEND_UNKNOWN, 없으면 SEND_FAILED. 그 시도가 아직 최신일 때만
   *
   * @return 바꾼 상태. 다른 시도가 이미 가져갔거나 끝났으면 empty
   */
  Optional<DraftStatus> finish(UUID draftId, int attempt, String error, boolean uncertain) {
    return status(
        """
        UPDATE draft
           SET send_uncertain = send_uncertain OR :uncertain,
               status = CASE WHEN send_uncertain OR :uncertain THEN 'SEND_UNKNOWN' ELSE 'SEND_FAILED' END,
               send_error = :error, next_send_at = NULL, next_prepare_at = NULL, updated_at = now()
         WHERE id = :id AND status = 'SENDING' AND send_attempt = :attempt
        RETURNING status
        """,
        params(draftId)
            .addValue("attempt", attempt)
            .addValue("error", error)
            .addValue("uncertain", uncertain));
  }

  /**
   * 회수 시점에 상한에 닿은 SENDING 종료. 결과가 반영되지 않은 건(next_send_at NULL)은 마지막 시도의 저장 여부를 모르므로 SEND_UNKNOWN
   *
   * @return 바꾼 상태. 그 사이 상태가 바뀌었으면 empty
   */
  Optional<DraftStatus> finishExhausted(
      UUID draftId, int readAttempt, int maxAttempts, Duration lease) {
    return status(
        """
        UPDATE draft
           SET send_uncertain = send_uncertain OR next_send_at IS NULL,
               status = CASE WHEN send_uncertain OR next_send_at IS NULL
                             THEN 'SEND_UNKNOWN' ELSE 'SEND_FAILED' END,
               send_error = 'MAX_ATTEMPTS', next_send_at = NULL,
               next_prepare_at = NULL, updated_at = now()
         WHERE id = :id AND status = 'SENDING' AND send_attempt = :read AND send_attempt >= :max
           AND (next_prepare_at IS NULL OR next_prepare_at <= now())
           AND ((next_send_at IS NOT NULL AND next_send_at <= now())
                OR (next_send_at IS NULL AND sending_started_at <= %s))
        RETURNING status
        """
            .formatted(LEASE_CUTOFF),
        params(draftId)
            .addValue("read", readAttempt)
            .addValue("max", maxAttempts)
            .addValue("leaseMillis", lease.toMillis()));
  }

  /**
   * 본문 생성 실패를 HTTP 시도와 별도로 기록. 상한 전에는 다음 생성 시각만 미룸. 상한이면 확실한 건 SEND_FAILED, 이전 HTTP 결과가 불명인 건
   * SEND_UNKNOWN 으로 종료
   */
  Optional<PreparationFailure> recordPreparationFailure(
      SendTask task, int maxAttempts, Duration retryDelay, Duration lease) {
    MapSqlParameterSource values =
        params(task.draftId())
            .addValue("read", task.readAttempt())
            .addValue("max", maxAttempts)
            .addValue("delayMillis", retryDelay.toMillis())
            .addValue("leaseMillis", lease.toMillis())
            .addValue("stale", task.kind() == SendTask.Kind.STALE);

    String commonSet =
        """
        prepare_attempt = prepare_attempt + 1,
        send_error = 'PAYLOAD_UNAVAILABLE',
        next_prepare_at = CASE WHEN prepare_attempt + 1 >= :max THEN NULL
                               ELSE now() + (:delayMillis * (prepare_attempt + 1)
                                             * interval '1 millisecond') END,
        updated_at = now()
        """;
    String sql =
        switch (task.kind()) {
          case MANUAL -> throw new IllegalArgumentException("다시 보내기 본문 실패는 abandonResend 로 처리");
          case INITIAL ->
              """
              UPDATE draft
                 SET status = CASE WHEN prepare_attempt + 1 >= :max
                                   THEN 'SEND_FAILED' ELSE status END,
                     %s
               WHERE id = :id AND status = 'CONFIRMED'
                 AND (next_prepare_at IS NULL OR next_prepare_at <= now())
              RETURNING prepare_attempt, status
              """
                  .formatted(commonSet);
          case RETRY, STALE ->
              """
              UPDATE draft
                 SET send_uncertain = send_uncertain OR :stale,
                     status = CASE WHEN prepare_attempt + 1 >= :max
                                   THEN CASE WHEN send_uncertain OR :stale
                                             THEN 'SEND_UNKNOWN' ELSE 'SEND_FAILED' END
                                   ELSE status END,
                     next_send_at = CASE WHEN prepare_attempt + 1 >= :max
                                         THEN NULL ELSE next_send_at END,
                     %s
               WHERE id = :id AND status = 'SENDING' AND send_attempt = :read
                 AND (next_prepare_at IS NULL OR next_prepare_at <= now())
                 AND %s
              RETURNING prepare_attempt, status
              """
                  .formatted(
                      commonSet,
                      task.kind() == SendTask.Kind.RETRY
                          ? "next_send_at IS NOT NULL AND next_send_at <= now()"
                          : "next_send_at IS NULL AND sending_started_at <= " + LEASE_CUTOFF);
        };
    List<PreparationFailure> failures =
        jdbc.query(
            sql,
            values,
            (rs, row) ->
                new PreparationFailure(
                    rs.getInt("prepare_attempt"), DraftStatus.valueOf(rs.getString("status"))));
    return failures.stream().findFirst();
  }

  /**
   * 다시 보내기 본문 생성 실패. 자동 재시도 없이 대기 요청만 지우고 SEND_UNKNOWN 유지(간호사가 다시 누를 수 있게)
   *
   * @return 지웠으면 true. 그 사이 선점됐거나 요청이 없으면 false
   */
  boolean abandonResend(UUID draftId, String error) {
    return jdbc.update(
            """
            UPDATE draft
               SET resend_requested_at = NULL, send_error = :error, updated_at = now()
             WHERE id = :id AND status = 'SEND_UNKNOWN' AND resend_requested_at IS NOT NULL
            """,
            params(draftId).addValue("error", error))
        == 1;
  }

  /**
   * 간호사의 다시 보내기 요청을 남김(SEND_UNKNOWN 만)
   *
   * @return 새로 남겼으면 true. 이미 대기 요청이 있거나 SEND_UNKNOWN 이 아니면 false
   */
  boolean requestResend(UUID draftId, String staffId) {
    return jdbc.update(
            """
            UPDATE draft
               SET resend_requested_at = now(), resend_requested_by = :staffId, updated_at = now()
             WHERE id = :id AND status = 'SEND_UNKNOWN' AND resend_requested_at IS NULL
            """,
            params(draftId).addValue("staffId", staffId))
        == 1;
  }

  /** 다시 보내기 응답용 현재 상태. 초안이 없으면 empty */
  Optional<ResendState> resendState(UUID draftId) {
    return jdbc
        .query(
            "SELECT status, resend_requested_at, resend_requested_by FROM draft WHERE id = :id",
            params(draftId),
            (rs, row) -> {
              OffsetDateTime requestedAt =
                  rs.getObject("resend_requested_at", OffsetDateTime.class);
              return new ResendState(
                  DraftStatus.valueOf(rs.getString("status")),
                  requestedAt == null ? null : requestedAt.toInstant(),
                  rs.getString("resend_requested_by"));
            })
        .stream()
        .findFirst();
  }

  /**
   * 회수 후보. 네 종류를 처리 예정 시각(due) 하나로 합쳐 오래된 순서(같으면 id)로 최대 {@code limit} 건. 선점 없이 읽기만
   *
   * <ul>
   *   <li>CONFIRMED 이고 확정 후 lease 가 지남(due = 확정 + lease): 커밋 뒤 큐에 못 들어갔거나 그 사이 프로세스가 종료됨
   *   <li>SENDING 이고 next_send_at 이 지남(due = next_send_at): 결과가 반영된 재시도 대기
   *   <li>SENDING 이고 next_send_at 없이 선점 후 lease 가 지남(due = 선점 + lease): 결과 미반영
   *   <li>SEND_UNKNOWN 이고 다시 보내기 대기 요청이 있음(due = 요청 시각): 커밋 뒤 큐에 못 들어갔거나 그 사이 종료
   * </ul>
   *
   * <p>종류별로 따로 자르지 않고 due 로 함께 정렬 → 확정이 계속 들어와도 오래 기다린 재시도·회수가 밀리지 않음. 각 종류는 자기 부분 인덱스로 {@code
   * limit} 건까지만 읽고 합침
   */
  List<Candidate> findCandidates(Duration lease, int limit) {
    return jdbc.query(
        """
        SELECT id, kind, send_attempt FROM (
            (SELECT id, 'INITIAL' AS kind, send_attempt,
                    CASE WHEN prepare_attempt > 0 THEN next_prepare_at ELSE %1$s END AS due_at
               FROM draft
              WHERE status = 'CONFIRMED'
                AND ((prepare_attempt = 0 AND confirmed_at <= %2$s)
                     OR (prepare_attempt > 0 AND next_prepare_at <= now()))
              ORDER BY due_at, id LIMIT :limit)
            UNION ALL
            (SELECT id, 'RETRY' AS kind, send_attempt,
                    GREATEST(next_send_at, COALESCE(next_prepare_at, next_send_at)) AS due_at
               FROM draft
              WHERE status = 'SENDING' AND next_send_at IS NOT NULL AND next_send_at <= now()
                AND (next_prepare_at IS NULL OR next_prepare_at <= now())
              ORDER BY due_at, id LIMIT :limit)
            UNION ALL
            (SELECT id, 'STALE' AS kind, send_attempt,
                    GREATEST(%3$s, COALESCE(next_prepare_at, %3$s)) AS due_at
               FROM draft
              WHERE status = 'SENDING' AND next_send_at IS NULL AND sending_started_at <= %2$s
                AND (next_prepare_at IS NULL OR next_prepare_at <= now())
              ORDER BY due_at, id LIMIT :limit)
            UNION ALL
            (SELECT id, 'MANUAL' AS kind, send_attempt, resend_requested_at AS due_at
               FROM draft
              WHERE status = 'SEND_UNKNOWN' AND resend_requested_at IS NOT NULL
              ORDER BY due_at, id LIMIT :limit)
        ) candidate
        ORDER BY due_at, id
        LIMIT :limit
        """
            .formatted(
                "confirmed_at + (:leaseMillis * interval '1 millisecond')",
                LEASE_CUTOFF,
                "sending_started_at + (:leaseMillis * interval '1 millisecond')"),
        new MapSqlParameterSource()
            .addValue("leaseMillis", lease.toMillis())
            .addValue("limit", limit),
        (rs, row) ->
            new Candidate(
                rs.getObject("id", UUID.class),
                SendTask.Kind.valueOf(rs.getString("kind")),
                rs.getInt("send_attempt")));
  }

  private OptionalInt claim(String sql, MapSqlParameterSource params) {
    List<Integer> attempts = jdbc.query(sql, params, (rs, row) -> rs.getInt(1));
    return attempts.isEmpty() ? OptionalInt.empty() : OptionalInt.of(attempts.getFirst());
  }

  private Optional<DraftStatus> status(String sql, MapSqlParameterSource params) {
    List<DraftStatus> statuses =
        jdbc.query(sql, params, (rs, row) -> DraftStatus.valueOf(rs.getString(1)));
    return statuses.stream().findFirst();
  }

  private static MapSqlParameterSource params(UUID draftId) {
    return new MapSqlParameterSource(Map.of("id", draftId));
  }

  /** 회수 후보 하나 */
  record Candidate(UUID draftId, SendTask.Kind kind, int attempt) {}

  /** 다시 보내기 대기 요청 상태 */
  record ResendState(DraftStatus status, Instant requestedAt, String requestedBy) {}

  /** 본문 생성 실패 반영 결과 */
  record PreparationFailure(int attempt, DraftStatus status) {
    boolean finished() {
      return status == DraftStatus.SEND_FAILED || status == DraftStatus.SEND_UNKNOWN;
    }
  }
}
