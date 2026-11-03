package com.ssafy.nightingale.charting.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Android가 가까운 순서로 보낸 환자 태그 후보. 미등록 태그도 원문 그대로 보존한다. */
@Entity
@Table(name = "capture_candidate_tag")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CaptureCandidateTag {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "capture_id", nullable = false, updatable = false)
  private UUID captureId;

  @Column(name = "candidate_order", nullable = false, updatable = false)
  private int candidateOrder;

  @Column(name = "tag_id", nullable = false, updatable = false)
  private String tagId;

  public static CaptureCandidateTag candidate(UUID captureId, int candidateOrder, String tagId) {
    CaptureCandidateTag candidate = new CaptureCandidateTag();
    candidate.captureId = captureId;
    candidate.candidateOrder = candidateOrder;
    candidate.tagId = tagId;
    return candidate;
  }
}
