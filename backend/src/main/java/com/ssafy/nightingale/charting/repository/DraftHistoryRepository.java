package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * 차팅 이력 목록 조회
 *
 * <ul>
 *   <li>조건(환자·작성자·커서)이 선택이라 JPQL 을 조건별로 조립. 선택 파라미터를 {@code :p is null or ...} 로 두지 않음
 *   <li>정렬: Capture 시각 최신순, 같으면 draftId. 커서는 마지막 항목의 (Capture 시각, draftId)
 *   <li>기간은 Capture 시각 반열린 구간 [from, to)
 * </ul>
 */
@Repository
public class DraftHistoryRepository {

  @PersistenceContext private EntityManager entityManager;

  /**
   * 이력 한 페이지
   *
   * @param emrPatientId 현재 지정 환자. null 이면 환자 조건 없음. 값이 있으면 MATCHED 만
   * @param staffId 녹음한 간호사({@code capture.staff_id}). null 이면 작성자 조건 없음
   * @param cursor 이전 페이지 마지막 항목. null 이면 첫 페이지
   * @param limit 가져올 최대 행 수
   */
  public List<DraftHistoryRow> find(
      String emrPatientId,
      String staffId,
      Collection<DraftStatus> statuses,
      Instant from,
      Instant to,
      Cursor cursor,
      int limit) {
    StringBuilder jpql =
        new StringBuilder(
            """
            select new com.ssafy.nightingale.charting.repository.DraftHistoryRow(
                   d.id, d.captureId, d.status, c.templateType, c.capturedAt, c.staffId,
                   d.emrPatientId, d.patientMatchStatus, d.confirmedAt,
                   a.id, a.status, a.durationMs)
              from Draft d
              join Capture c on c.id = d.captureId
              join AudioAsset a on a.id = c.audioAssetId
             where d.status in :statuses
               and c.capturedAt >= :from
               and c.capturedAt < :to
            """);
    if (emrPatientId != null) {
      jpql.append(" and d.emrPatientId = :patientId and d.patientMatchStatus = :matched");
    }
    if (staffId != null) {
      jpql.append(" and c.staffId = :staffId");
    }
    if (cursor != null) {
      jpql.append(
          " and (c.capturedAt < :cursorAt or (c.capturedAt = :cursorAt and d.id > :cursorId))");
    }
    jpql.append(" order by c.capturedAt desc, d.id");

    TypedQuery<DraftHistoryRow> query =
        entityManager.createQuery(jpql.toString(), DraftHistoryRow.class);
    query.setParameter("statuses", statuses);
    query.setParameter("from", from);
    query.setParameter("to", to);
    if (emrPatientId != null) {
      query.setParameter("patientId", emrPatientId);
      query.setParameter("matched", PatientMatchStatus.MATCHED);
    }
    if (staffId != null) {
      query.setParameter("staffId", staffId);
    }
    if (cursor != null) {
      query.setParameter("cursorAt", cursor.capturedAt());
      query.setParameter("cursorId", cursor.draftId());
    }
    return query.setMaxResults(limit).getResultList();
  }

  /** 이전 페이지 마지막 항목 위치 */
  public record Cursor(Instant capturedAt, UUID draftId) {}
}
