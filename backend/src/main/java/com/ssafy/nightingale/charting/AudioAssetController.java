package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.AudioAssetResponse;
import com.ssafy.nightingale.charting.dto.AudioPlaybackResponse;
import com.ssafy.nightingale.charting.dto.AudioUploadCompleteRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateResponse;
import com.ssafy.nightingale.charting.dto.TranscriptionResponse;
import com.ssafy.nightingale.charting.service.AudioAssetService;
import com.ssafy.nightingale.charting.stt.AudioTranscriptionService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CHT-01 원본 음성 업로드(앱)·재생(웹·앱)
 *
 * <ul>
 *   <li>흐름: 녹음 끝 → SHA-256 계산 → 발급 → uploadUrl 에 PUT(uploadHeaders 그대로) → complete → Capture 접수
 *   <li>파일 바이트는 서버를 거치지 않고 앱이 저장소(RustFS)로 직접 보냄
 *   <li>재생: 재생 버튼을 누를 때 playback 으로 URL 발급 → 그 URL 로 저장소에서 바로 GET
 *   <li>역할 검사(NURSE)는 SecurityConfig 가 본문 검증보다 먼저 함. 재생도 같은 역할
 *   <li>저장소를 끈 설정(nightingale.storage.enabled=false)에서는 등록 안 함
 * </ul>
 */
@Tag(name = "차팅", description = "CHT 구술 접수")
@RestController
@RequestMapping("/api/audio-assets")
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class AudioAssetController {

  private final AudioAssetService audioAssetService;
  private final AudioTranscriptionService transcriptionService;

  @Operation(
      summary = "CHT-01 음성 업로드 URL 발급",
      description =
          "권한: NURSE. 녹음이 끝난 파일의 형식·크기·SHA-256(base64, 필수)을 받고 제한시간 PUT URL 을 준다. "
              + "PUT 에는 uploadHeaders 를 그대로 붙인다(Content-Length 는 HTTP 클라이언트가 자동). "
              + "같은 clientUploadId 를 다시 보내면 같은 자산: UPLOAD_PENDING 이면 새 URL, READY 면 URL 없이 상태만. "
              + "응답의 status 는 요청 시점 기준이고 최종 상태는 complete 응답으로 확인한다"
              + "(재발급 직후 다른 complete 가 끝나도 PENDING·새 URL 이 올 수 있으며, 같은 파일을 다시 올려도 결과는 같다). "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, "
              + "409 CHARTING_AUDIO_UPLOAD_ID_REUSED(같은 ID 에 다른 파일 정보)·CHARTING_AUDIO_FAILED(새 ID 로 다시)·"
              + "CHARTING_AUDIO_EXPIRED(24시간 미접수 만료·새 ID로 다시)·"
              + "CHARTING_AUDIO_DELETED(초안 폐기로 삭제·재생성 금지), "
              + "503 CHARTING_STORAGE_UNAVAILABLE")
  @SecurityRequirement(name = "bearer")
  @ApiResponse(responseCode = "200", description = "발급 또는 기존 자산")
  @ApiResponse(responseCode = "400", description = "요청 값 오류(체크섬 없음·형식 틀림, 허용 안 된 형식, 100 MiB 초과)")
  @ApiResponse(responseCode = "409", description = "업로드 ID 재사용, 검증 실패·초안 폐기로 삭제된 음성")
  @ApiResponse(responseCode = "503", description = "저장소 공개 주소 미설정·장애")
  @PostMapping
  public AudioUploadCreateResponse issueUpload(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Valid @RequestBody AudioUploadCreateRequest request) {
    return audioAssetService.issueUpload(staffIdOf(nurse), request);
  }

  @Operation(
      summary = "CHT-01 음성 업로드 완료",
      description =
          "권한: NURSE(본인 음성만). 저장소의 실제 객체 크기·형식·SHA-256 을 발급 때 값과 대조해 READY 로 바꾼다. "
              + "이미 READY 면 처음 결과 그대로. "
              + "오류: 404 CHARTING_AUDIO_NOT_FOUND, 403 CHARTING_AUDIO_NOT_OWNED, "
              + "409 CHARTING_AUDIO_NOT_UPLOADED(아직 업로드 전, 잠시 뒤 재시도)·CHARTING_AUDIO_UPLOAD_MISMATCH·"
              + "CHARTING_AUDIO_FAILED(새 clientUploadId 로 처음부터)·"
              + "CHARTING_AUDIO_EXPIRED(24시간 미접수 만료·새 ID로 다시)·"
              + "CHARTING_AUDIO_DELETED(초안 폐기로 삭제·재생성 금지), "
              + "503 CHARTING_STORAGE_UNAVAILABLE(재시도)")
  @SecurityRequirement(name = "bearer")
  @ApiResponse(responseCode = "200", description = "READY")
  @ApiResponse(responseCode = "403", description = "다른 직원의 음성")
  @ApiResponse(responseCode = "404", description = "음성 자산 없음")
  @ApiResponse(responseCode = "409", description = "업로드 전, 불일치, 검증 실패·초안 폐기로 삭제된 음성")
  @ApiResponse(responseCode = "503", description = "저장소 장애. 상태는 그대로라 재시도 가능")
  @PostMapping("/{audioAssetId}/complete")
  public AudioAssetResponse complete(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID audioAssetId,
      @Valid @RequestBody AudioUploadCompleteRequest request) {
    return audioAssetService.complete(staffIdOf(nurse), audioAssetId, request);
  }

  @Operation(
      summary = "CHT-01 서버 STT(전사)",
      description =
          "권한: NURSE(본인 음성만). READY 음성을 서버 STT(GMS whisper-1)로 전사해 구간·단어 시각을 돌려준다. 저장하지 않는다. "
              + "앱은 기기 화자 분리 결과를 이 구간에 붙여 /api/captures 발화를 만든다. 동기 호출이라 30분 녹음은 수십 초 걸릴 수 있다. "
              + "오류: 404 CHARTING_AUDIO_NOT_FOUND, 403 CHARTING_AUDIO_NOT_OWNED, 409 CHARTING_AUDIO_NOT_READY, "
              + "502 CHARTING_TRANSCRIPTION_FAILED(재시도), 503 CHARTING_STORAGE_UNAVAILABLE")
  @SecurityRequirement(name = "bearer")
  @ApiResponse(responseCode = "200", description = "전사 결과. 말소리가 없으면 segments 가 빈 배열")
  @PostMapping("/{audioAssetId}/transcription")
  public TranscriptionResponse transcribe(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID audioAssetId) {
    return transcriptionService.transcribe(staffIdOf(nurse), audioAssetId);
  }

  @Operation(
      summary = "CHT-01 음성 재생 URL 발급",
      description =
          "권한: NURSE(작성자 제한 없음). READY 음성의 서명 GET URL 을 준다(기본 30분). "
              + "초안 상태(확정·전송·복사 후 포함)와 상관없이 READY 인 동안 재생할 수 있다. "
              + "재생 버튼을 누를 때 받고, 저장소가 403(만료)을 주면 한 번 다시 받는다. "
              + "저장소 404(객체 없음)는 다시 받지 말고 음성 없음으로 표시한다. "
              + "응답과 음성 모두 캐시하지 않는다(Cache-Control: no-store). "
              + "오류: 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, 404 CHARTING_AUDIO_NOT_FOUND, "
              + "409 CHARTING_AUDIO_NOT_PLAYABLE(READY 아님), 503 CHARTING_STORAGE_UNAVAILABLE")
  @SecurityRequirement(name = "bearer")
  @ApiResponse(responseCode = "200", description = "재생 URL")
  @ApiResponse(responseCode = "404", description = "음성 자산 없음")
  @ApiResponse(responseCode = "409", description = "READY 가 아닌 음성")
  @ApiResponse(responseCode = "503", description = "저장소 공개 주소 미설정·서명 실패")
  @GetMapping("/{audioAssetId}/playback")
  public ResponseEntity<AudioPlaybackResponse> playback(@PathVariable UUID audioAssetId) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(audioAssetService.issuePlayback(audioAssetId));
  }

  /** SecurityConfig 가 NURSE 만 통과시켜 null 은 설정 누락일 때뿐. 500 대신 401 */
  private static String staffIdOf(NurseRef nurse) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return nurse.staffId();
  }
}
