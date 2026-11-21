package com.ssafy.nightingale.charting.pipeline;

import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.dto.ServerCaptureJobResponse;
import com.ssafy.nightingale.charting.dto.ServerCaptureRequest;
import com.ssafy.nightingale.charting.dto.TranscriptionResponse;
import com.ssafy.nightingale.charting.dto.UtteranceDto;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.service.CaptureProgressNotifier;
import com.ssafy.nightingale.charting.service.CaptureService;
import com.ssafy.nightingale.charting.stt.AudioTranscriptionService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * 서버 처리 접수(B). 요청을 받으면 바로 작업 ID 를 돌려주고, 뒤에서 STT → 화자 붙이기 → 역할 배정 → 발화 변환 → {@link
 * CaptureService#accept} 를 한다. 접수 뒤로는 기존 흐름(초안 생성 등)과 같다.
 *
 * <ul>
 *   <li>작업 상태는 메모리에만 둔다(시연용). 서버가 다시 켜지면 사라지고, 앱이 같은 clientCaptureId 로 다시 보내면 이어진다: 이미 접수됐으면 그 접수를,
 *       아니면 새 작업
 *   <li>같은 clientCaptureId 로 처리 중이거나 끝난 작업이 있으면 그 작업을 돌려준다. 실패한 작업만 새로 시작한다
 *   <li>한 시간 지난 작업은 지운다
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class ServerCaptureService implements DisposableBean {

  static final Duration JOB_TTL = Duration.ofHours(1);

  private final AudioTranscriptionService transcriptionService;
  private final AudioAssetRepository audioAssetRepository;
  private final CaptureRepository captureRepository;
  private final CaptureService captureService;
  private final CaptureProgressNotifier progress;
  private final ExecutorService executor = Executors.newFixedThreadPool(2);

  private final Map<UUID, Job> jobs = new ConcurrentHashMap<>();
  private final Map<String, UUID> jobByKey = new ConcurrentHashMap<>();

  public ServerCaptureService(
      AudioTranscriptionService transcriptionService,
      AudioAssetRepository audioAssetRepository,
      CaptureRepository captureRepository,
      CaptureService captureService,
      CaptureProgressNotifier progress) {
    this.transcriptionService = transcriptionService;
    this.audioAssetRepository = audioAssetRepository;
    this.captureRepository = captureRepository;
    this.captureService = captureService;
    this.progress = progress;
  }

  private static final class Job {
    final UUID id = UUID.randomUUID();
    final String staffId;
    final Instant createdAt = Instant.now();
    volatile String status = "PROCESSING";
    volatile UUID captureId;
    volatile String errorCode;
    volatile String message;
    volatile List<UtteranceDto> utterances = List.of();
    volatile boolean lowConfidence;

    Job(String staffId) {
      this.staffId = staffId;
    }

    ServerCaptureJobResponse view() {
      return new ServerCaptureJobResponse(
          id, status, captureId, errorCode, message, utterances, lowConfidence);
    }
  }

  public ServerCaptureJobResponse submit(
      String staffId, String wardId, ServerCaptureRequest request) {
    evictOld();
    String key = staffId + ":" + request.clientCaptureId();
    Optional<UUID> captured =
        captureRepository
            .findByStaffIdAndClientCaptureId(staffId, request.clientCaptureId())
            .map(Capture::getId);
    if (captured.isPresent()) {
      Job done = new Job(staffId);
      done.status = "ACCEPTED";
      done.captureId = captured.get();
      jobs.put(done.id, done);
      jobByKey.put(key, done.id);
      return done.view();
    }
    synchronized (this) {
      UUID existingId = jobByKey.get(key);
      Job existing = existingId == null ? null : jobs.get(existingId);
      if (existing != null && !"FAILED".equals(existing.status)) {
        return existing.view();
      }
      Job job = new Job(staffId);
      jobs.put(job.id, job);
      jobByKey.put(key, job.id);
      progress.progress(wardId, request.visitId(), CaptureProgressNotifier.UPLOADED);
      executor.submit(() -> run(job, staffId, wardId, request));
      return job.view();
    }
  }

  public ServerCaptureJobResponse get(String staffId, UUID jobId) {
    Job job = jobs.get(jobId);
    if (job == null || !job.staffId.equals(staffId)) {
      throw new BusinessException(ErrorCode.CHARTING_SERVER_JOB_NOT_FOUND);
    }
    return job.view();
  }

  private void run(Job job, String staffId, String wardId, ServerCaptureRequest request) {
    long t = System.currentTimeMillis();
    try {
      UUID audioAssetId = request.audio().audioAssetId();
      progress.progress(wardId, request.visitId(), CaptureProgressNotifier.TRANSCRIBING);
      TranscriptionResponse stt = transcriptionService.transcribe(staffId, audioAssetId);
      long durationMs =
          audioAssetRepository
              .findById(audioAssetId)
              .map(a -> a.getDurationMs() == null ? Long.MAX_VALUE : a.getDurationMs())
              .orElse(Long.MAX_VALUE);
      progress.progress(wardId, request.visitId(), CaptureProgressNotifier.ASSIGNING);
      List<SpeechSegment> segs = toSegments(stt, durationMs);
      List<SpeechSegment> diar =
          request.speakerTurns().stream()
              .map(d -> SpeechSegment.turn(d.start(), d.end(), d.cluster()))
              .toList();
      List<SpeechSegment> merged = SegmentMerge.attachClusters(segs, diar);
      RoleAssigner.Assignment roles =
          RoleAssigner.assign(
              merged,
              request.nurseSimilarity() == null ? Map.of() : request.nurseSimilarity(),
              RoleAssigner.DEFAULT_THRESHOLD);
      List<UtteranceDto> utterances = UtteranceBuilder.convert(merged, roles);
      job.utterances = utterances;
      job.lowConfidence = roles.lowConfidence();
      if (utterances.isEmpty()) {
        job.status = "NO_SPEECH";
        progress.progress(
            wardId, request.visitId(), CaptureProgressNotifier.NO_SPEECH, null, "말소리를 인식하지 못함");
        log.info(
            "server capture no speech jobId={} tookMs={}", job.id, System.currentTimeMillis() - t);
        return;
      }
      UUID captureId =
          captureService.accept(
              staffId,
              wardId,
              new CaptureCreateRequest(
                  request.clientCaptureId(),
                  request.capturedAt(),
                  request.templateType(),
                  request.candidateTagIds(),
                  request.alertId(),
                  request.visitId(),
                  request.audio(),
                  utterances));
      job.captureId = captureId;
      job.status = "ACCEPTED";
      progress.progress(
          wardId, request.visitId(), CaptureProgressNotifier.DRAFTING, captureId, null);
      log.info(
          "server capture accepted jobId={} captureId={} utterances={} clusters={} tookMs={}",
          job.id,
          captureId,
          utterances.size(),
          roles.roles().size(),
          System.currentTimeMillis() - t);
    } catch (BusinessException e) {
      job.errorCode = e.getErrorCode().name();
      job.message = e.getMessage();
      job.status = "FAILED";
      log.warn("server capture failed jobId={} code={}", job.id, job.errorCode);
      progress.progress(
          wardId, request.visitId(), CaptureProgressNotifier.FAILED, null, job.message);
    } catch (RuntimeException e) {
      job.errorCode = ErrorCode.COMMON_INTERNAL_SERVER_ERROR.name();
      job.message = "서버 처리 중 오류";
      job.status = "FAILED";
      log.warn("server capture error jobId={}", job.id, e);
      progress.progress(
          wardId, request.visitId(), CaptureProgressNotifier.FAILED, null, job.message);
    }
  }

  /**
   * STT 결과 → 구간. 단어는 토큰("▁" + 단어)이 되어 화자가 바뀌는 곳을 나누는 데 쓰인다. 발화 끝이 업로드 때 알린 음성 길이를 넘으면 접수가 거절되므로 그
   * 길이로 자른다
   */
  static List<SpeechSegment> toSegments(TranscriptionResponse stt, long durationMs) {
    double limit = durationMs == Long.MAX_VALUE ? Double.MAX_VALUE : durationMs / 1000.0 - 0.001;
    List<SpeechSegment> out = new ArrayList<>();
    for (TranscriptionResponse.Segment s : stt.segments()) {
      if (s.text().isBlank() || s.start() >= limit) {
        continue;
      }
      double start = Math.max(0, s.start());
      double end = Math.min(Math.max(s.end(), start), limit);
      List<SpeechSegment.Token> tokens = new ArrayList<>();
      for (TranscriptionResponse.Word w : s.words()) {
        if (!w.word().isBlank()) {
          tokens.add(
              new SpeechSegment.Token(
                  Math.min(Math.max(w.start(), start), end), "▁" + w.word().trim()));
        }
      }
      out.add(new SpeechSegment(start, end, s.text().trim(), null, tokens));
    }
    return out;
  }

  private void evictOld() {
    Instant cutoff = Instant.now().minus(JOB_TTL);
    jobs.values().removeIf(j -> j.createdAt.isBefore(cutoff) && !"PROCESSING".equals(j.status));
    jobByKey.values().removeIf(id -> !jobs.containsKey(id));
  }

  @Override
  public void destroy() {
    executor.shutdownNow();
  }
}
