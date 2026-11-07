package com.ssafy.nightingale.charting.domain;

import com.ssafy.nightingale.charting.FieldSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

/** 간호사 작성값(value)과 AI 참고값(initialValue)을 분리한 필드. 표시 정의는 TemplateCatalog가 제공한다. */
@Entity
@Table(name = "draft_field")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DraftField {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "draft_id", nullable = false, updatable = false)
  private UUID draftId;

  /** draft.captureId와 같은 값. 근거 발화가 같은 접수의 것인지 복합 FK로 확인하는 데 쓴다. */
  @Column(name = "capture_id", nullable = false, updatable = false)
  private UUID captureId;

  @Column(name = "field_key", nullable = false, updatable = false)
  private String fieldKey;

  @Column private String value;

  @Enumerated(EnumType.STRING)
  @Column
  private FieldSource source;

  /** AI 참고본. value/source(간호사 작성본)와 독립적으로 생성·재생성한다. */
  @Column(name = "initial_value")
  private String initialValue;

  @Enumerated(EnumType.STRING)
  @Column(name = "initial_source")
  private FieldSource initialSource;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** 값이 아직 없는 템플릿 필드. */
  public static DraftField empty(Draft draft, String fieldKey) {
    DraftField field = new DraftField();
    field.attachTo(draft);
    field.fieldKey = fieldKey;
    return field;
  }

  /** AI 참고값을 가진 필드. 간호사 작성값은 처음부터 빈칸이다. */
  public static DraftField valued(Draft draft, String fieldKey, String value, FieldSource source) {
    if (source == FieldSource.NURSE_EDIT) {
      throw new IllegalArgumentException("초안 생성 시 값의 출처는 NURSE_EDIT일 수 없다");
    }
    DraftField field = new DraftField();
    field.attachTo(draft);
    field.fieldKey = fieldKey;
    field.initialValue = value;
    field.initialSource = source;
    return field;
  }

  /** 간호사가 실제 내용이 있는 값으로 수정한다. 생성 시 값과 근거 연결은 그대로 둔다. */
  public void editByNurse(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("간호사 수정 값은 비어 있을 수 없다");
    }
    this.value = value;
    this.source = FieldSource.NURSE_EDIT;
  }

  /** 간호사가 필드를 비운다. 초기값과 근거 연결은 감사·비교를 위해 그대로 둔다. */
  public void clear() {
    this.value = null;
    this.source = null;
  }

  /** AI 참고본만 갱신한다. 간호사 작성 값과 출처는 절대 변경하지 않는다. */
  public void regenerate(String value) {
    this.initialValue = value;
    this.initialSource = value == null ? null : FieldSource.LLM;
  }

  private void attachTo(Draft draft) {
    this.draftId = Objects.requireNonNull(draft.getId(), "저장된 초안에만 필드를 만들 수 있다");
    this.captureId = draft.getCaptureId();
  }
}
