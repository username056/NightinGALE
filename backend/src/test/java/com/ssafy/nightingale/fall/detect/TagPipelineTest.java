package com.ssafy.nightingale.fall.detect;

import static com.ssafy.nightingale.fall.detect.FallTestData.batch;
import static com.ssafy.nightingale.fall.detect.FallTestData.score;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.nightingale.fall.scoring.FallScorer;
import com.ssafy.nightingale.fall.scoring.ScoreRequest;
import com.ssafy.nightingale.fall.scoring.WindowScore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 버퍼 → AI 점수 → 판정 → 경보 쓰기가 이어지는지. AI·경보는 가짜. Docker 불필요 */
class TagPipelineTest {

  private final FallAlertWriter writer = mock(FallAlertWriter.class);
  private final List<ScoreRequest> requests = new ArrayList<>();

  @Test
  void eachWindowSendsTheLastTwoSecondsToTheAi() {
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.1)));

    pipeline.process(batch("b1", 1, 150));

    // 100샘플째 첫 창, 이후 10샘플마다
    assertThat(requests).hasSize(6);
    assertThat(requests.getFirst().samples()).hasSize(100);
    assertThat(requests.getFirst().tagId()).isEqualTo(FallTestData.TAG);
    assertThat(requests.getFirst().placement()).isEqualTo("chest_left");
    assertThat(requests.getLast().samples().getLast().seq()).isEqualTo(150);
    verify(writer, never()).create(any(), any());
  }

  @Test
  void consecutiveHighScoresCreateOneAlertThenUpdateIt() {
    UUID alertId = UUID.randomUUID();
    when(writer.create(any(), any())).thenReturn(alertId);
    when(writer.update(eq(alertId), any())).thenReturn(true);
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)));

    pipeline.process(batch("b1", 1, 150));

    // 창 6개: 2번째 창에서 경보 생성, 3~6번째는 같은 경보 갱신
    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer).create(created.capture(), any());
    assertThat(created.getValue().eventId()).isEqualTo(FallTestData.TAG + ":b1:110");
    ArgumentCaptor<FallAlarm> updated = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer, times(4)).update(eq(alertId), updated.capture());
    assertThat(updated.getValue().nAlarms()).isEqualTo(5);
  }

  /** 넘어진 곳 구역은 경보를 만들 때 한 번 잡고, 묶인 창으로 payload 를 갈아끼워도 그대로 둔다(그 사이 위치가 바뀌어도) */
  @Test
  void alertCarriesTheZoneWhereThePatientFellAndKeepsItOnUpdates() {
    UUID alertId = UUID.randomUUID();
    when(writer.zoneOf(FallTestData.TAG)).thenReturn("toilet", "corridor");
    when(writer.create(any(), any())).thenReturn(alertId);
    when(writer.update(eq(alertId), any())).thenReturn(true);
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)));

    pipeline.process(batch("b1", 1, 150));

    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer).create(created.capture(), any());
    assertThat(created.getValue().zoneId()).isEqualTo("toilet");
    assertThat(created.getValue().payload()).containsEntry("zoneId", "toilet");
    ArgumentCaptor<FallAlarm> updated = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer, times(4)).update(eq(alertId), updated.capture());
    assertThat(updated.getAllValues())
        .allSatisfy(a -> assertThat(a.payload()).containsEntry("zoneId", "toilet"));
    verify(writer, times(1)).zoneOf(any());
  }

  /** 위치를 모르면(unknown·수신 없음) 구역 없이 경보를 만든다. 경보는 막지 않는다 */
  @Test
  void unknownPositionStillCreatesTheAlertWithoutZone() {
    when(writer.create(any(), any())).thenReturn(UUID.randomUUID());
    when(writer.update(any(), any())).thenReturn(true);
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)));

    pipeline.process(batch("b1", 1, 150));

    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer).create(created.capture(), any());
    assertThat(created.getValue().zoneId()).isNull();
    assertThat(created.getValue().payload()).containsEntry("zoneId", null);
  }

  @Test
  void confirmedAlertIsNotReopenedAndANewOneIsCreated() {
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    when(writer.create(any(), any())).thenReturn(first, second);
    when(writer.update(eq(first), any())).thenReturn(false);
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)));

    pipeline.process(batch("b1", 1, 120));

    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer, times(2)).create(created.capture(), any());
    assertThat(created.getAllValues())
        .extracting(FallAlarm::eventId)
        .containsExactly(FallTestData.TAG + ":b1:110", FallTestData.TAG + ":b1:120");
  }

  @Test
  void aiFailureMeansNoAlarm() {
    TagPipeline pipeline = pipeline(r -> Optional.empty());

    pipeline.process(batch("b1", 1, 150));

    verify(writer, never()).create(any(), any());
  }

  @Test
  void alertWriteFailureIsRetriedWithTheSameEventId() {
    UUID alertId = UUID.randomUUID();
    when(writer.create(any(), any()))
        .thenThrow(new IllegalStateException("db down"))
        .thenReturn(alertId);
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)));

    pipeline.process(batch("b1", 1, 120));

    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer, times(2)).create(created.capture(), any());
    assertThat(created.getAllValues())
        .extracting(FallAlarm::eventId)
        .containsOnly(FallTestData.TAG + ":b1:110");
  }

  @Test
  void failedAlertIsRetriedEvenAfterTheScoreDrops() {
    UUID alertId = UUID.randomUUID();
    when(writer.create(any(), any()))
        .thenThrow(new IllegalStateException("db down"))
        .thenThrow(new IllegalStateException("db down"))
        .thenReturn(alertId);
    // 넘어진 직후 두 창만 높고, 그 뒤 움직임이 없어 점수가 내려감
    TagPipeline pipeline = pipeline(r -> Optional.of(score(requests.size() <= 2 ? 0.9 : 0.1)));

    pipeline.process(batch("b1", 1, 140));

    // 110 창에서 실패 → 120 창(낮음)에서 다시 실패 → 130 창(낮음)에서 성공. 그 뒤로는 시도하지 않음
    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer, times(3)).create(created.capture(), any());
    assertThat(created.getAllValues())
        .extracting(FallAlarm::eventId)
        .containsOnly(FallTestData.TAG + ":b1:110");
  }

  /** 첫 경보 창(seq 110) 끝 = 태그 시각 2.2초 */
  private static final Instant FIRST_ALARM = Instant.parse("2026-11-03T05:00:02.200Z");

  @Test
  void withMmwaveGateTheAlertWaitsForPresentToAbsent() {
    UUID alertId = UUID.randomUUID();
    when(writer.create(any(), any())).thenReturn(alertId);
    MutableClock clock = new MutableClock(FIRST_ALARM.plusSeconds(1));
    MmwaveGate gate = new MmwaveGate(FallTestData.mmwave(true), clock);
    gate.record("a-c4001", true, List.of(), FIRST_ALARM.minusSeconds(3));
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)), gate);

    pipeline.process(batch("b1", 1, 150));
    verify(writer, never()).create(any(), any());

    // 넘어지고 3초 뒤 움직임이 멈춤(1 → 0). 가속도가 더 안 와도 mmWave 보고로 다시 확인해 경보
    gate.record(
        "a-c4001", false, List.of(new MmwaveGate.Change(0, false)), FIRST_ALARM.plusSeconds(3));
    pipeline.recheck();

    ArgumentCaptor<FallAlarm> created = ArgumentCaptor.forClass(FallAlarm.class);
    verify(writer).create(created.capture(), any());
    assertThat(created.getValue().eventId()).isEqualTo(FallTestData.TAG + ":b1:110");
    assertThat(created.getValue().nAlarms()).isEqualTo(5);
    assertThat(created.getValue().payload().get("radar"))
        .isEqualTo(
            java.util.Map.of(
                "sensor",
                "c4001",
                "sensorId",
                "a-c4001",
                "absentAt",
                FIRST_ALARM.plusSeconds(3).toString(),
                "afterFallMs",
                3000L));
  }

  @Test
  void withMmwaveGateNoDropMeansNoAlert() {
    MutableClock clock = new MutableClock(FIRST_ALARM.plusSeconds(1));
    MmwaveGate gate = new MmwaveGate(FallTestData.mmwave(true), clock);
    gate.record("a-c4001", true, List.of(), FIRST_ALARM);
    TagPipeline pipeline =
        pipeline(r -> Optional.of(score(requests.size() <= 2 ? 0.9 : 0.1)), gate);

    pipeline.process(batch("b1", 1, 150));
    // 확인 창(10초) + 5초가 지나 버린 뒤에는 0 이 와도 경보 없음
    clock.now = FIRST_ALARM.plusSeconds(16);
    pipeline.process(batch("b1", 151, 10));
    gate.record(
        "a-c4001", false, List.of(new MmwaveGate.Change(0, false)), FIRST_ALARM.plusSeconds(17));
    pipeline.recheck();
    pipeline.process(batch("b1", 161, 10));

    verify(writer, never()).create(any(), any());
  }

  @Test
  void withMmwaveGateAlreadyAbsentMeansNoAlert() {
    MutableClock clock = new MutableClock(FIRST_ALARM.plusSeconds(1));
    MmwaveGate gate = new MmwaveGate(FallTestData.mmwave(true), clock);
    gate.record("a-c4001", false, List.of(), FIRST_ALARM.minusSeconds(10));
    TagPipeline pipeline = pipeline(r -> Optional.of(score(0.9)), gate);

    pipeline.process(batch("b1", 1, 150));
    gate.record("a-c4001", false, List.of(), FIRST_ALARM.plusSeconds(3));
    pipeline.recheck();

    verify(writer, never()).create(any(), any());
  }

  private TagPipeline pipeline(Function<ScoreRequest, Optional<WindowScore>> ai) {
    return pipeline(ai, FallConfirm.ALWAYS);
  }

  private TagPipeline pipeline(
      Function<ScoreRequest, Optional<WindowScore>> ai, FallConfirm confirm) {
    FallScorer scorer =
        new FallScorer() {
          @Override
          public boolean enabled() {
            return true;
          }

          @Override
          public Optional<WindowScore> score(ScoreRequest request) {
            requests.add(request);
            return ai.apply(request);
          }
        };
    return new TagPipeline(FallTestData.TAG, FallTestData.settings(), scorer, writer, confirm);
  }

  private static final class MutableClock extends Clock {

    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
