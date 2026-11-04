package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 태그별 마지막 위치 메모리: 병동별 목록·환자로 찾기·스냅샷 복사·원자적 갱신. Docker 불필요. */
class LivePositionsTest {

  private final LivePositions store = new LivePositions();
  private final Instant t0 = Instant.parse("2026-11-04T01:00:00Z");

  @Test
  void byWardListsOnlyThatWardSortedByTag() {
    put("patient-tag-03", "ward-3", null, t0);
    put("patient-tag-01", "ward-3", null, t0);
    put("patient-tag-02", "ward-4", null, t0);

    assertThat(store.byWard("ward-3"))
        .extracting(PositionUpdated::targetId)
        .containsExactly("patient-tag-01", "patient-tag-03");
    assertThat(store.byWard("ward-4"))
        .extracting(PositionUpdated::targetId)
        .containsExactly("patient-tag-02");
    assertThat(store.byWard("ward-9")).isEmpty();
  }

  @Test
  void lastOfPatientPicksTheMostRecentlyReceivedTag() {
    put("tag-old", "ward-3", "P-0003", t0);
    put("tag-new", "ward-3", "P-0003", t0.plusSeconds(1));
    put("tag-other", "ward-3", "P-0004", t0.plusSeconds(2));

    assertThat(store.lastOfPatient("P-0003")).map(PositionUpdated::targetId).contains("tag-new");
    assertThat(store.lastOfPatient("P-0004")).map(PositionUpdated::targetId).contains("tag-other");
    assertThat(store.lastOfPatient("P-9999")).isEmpty();
    assertThat(store.lastOfPatient(null)).isEmpty();
    assertThat(store.lastOf("no-such-tag")).isEmpty();
  }

  @Test
  void snapshotIsACopyThatLaterChangesDoNotTouch() {
    put("tag-a", "ward-3", null, t0);
    Map<String, Tracked> snap = store.snapshot();

    put("tag-b", "ward-3", null, t0);
    store.clear();

    assertThat(snap).containsOnlyKeys("tag-a");
    assertThat(store.snapshot()).isEmpty();
  }

  @Test
  void computeSeesTheCurrentValueAndCanRemoveByReturningNull() {
    assertThat(
            store.compute(
                "tag-a",
                before -> {
                  assertThat(before).isNull();
                  return tracked("tag-a", "ward-3", null, t0);
                }))
        .isNotNull();
    Tracked kept = store.compute("tag-a", before -> before);
    assertThat(kept.receivedAt()).isEqualTo(t0);

    assertThat(store.compute("tag-a", before -> null)).isNull();
    assertThat(store.find("tag-a")).isEmpty();
  }

  private void put(String tag, String ward, String patient, Instant receivedAt) {
    store.compute(tag, before -> tracked(tag, ward, patient, receivedAt));
  }

  private static Tracked tracked(String tag, String ward, String patient, Instant receivedAt) {
    PositionUpdated position =
        new PositionUpdated(
            tag,
            TargetKind.PATIENT_TAG,
            patient,
            1.0,
            1.0,
            "corridor",
            PositionState.VALID,
            Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
            false);
    return new Tracked(position, receivedAt, receivedAt, ward);
  }
}
