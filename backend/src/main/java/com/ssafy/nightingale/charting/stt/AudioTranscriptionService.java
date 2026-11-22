package com.ssafy.nightingale.charting.stt;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.dto.TranscriptionResponse;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage;
import com.ssafy.nightingale.charting.storage.StorageUnavailableException;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * 업로드를 마친(READY) 본인 음성을 서버 STT 로 전사한다. 결과는 저장하지 않고 앱에 돌려준다.
 *
 * <p>앱은 이 결과에 기기 화자 분리를 붙여 /api/captures 로 접수한다. 접수 전 음성이어야 의미가 있지만 접수 뒤에도 막지는 않는다(재시도).
 */
@Slf4j
@Service
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class AudioTranscriptionService {

  private final AudioAssetRepository audioAssetRepository;
  private final AudioObjectStorage storage;
  private final WhisperTranscriptionClient client;

  public TranscriptionResponse transcribe(String staffId, UUID audioAssetId) {
    AudioAsset asset =
        audioAssetRepository
            .findById(audioAssetId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
    if (!asset.getOwnerStaffId().equals(staffId)) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_OWNED);
    }
    if (asset.getStatus() != AudioAssetStatus.READY) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_READY);
    }
    byte[] audio;
    try {
      audio =
          storage
              .download(asset.getObjectKey())
              .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
    } catch (StorageUnavailableException e) {
      log.warn("audio download failed audioAssetId={}", audioAssetId, e);
      throw new BusinessException(ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    }
    long t = System.currentTimeMillis();
    try {
      TranscriptionResponse result =
          client.transcribe(audio, "audio." + extensionOf(asset.getMimeType()));
      log.info(
          "transcribed audioAssetId={} bytes={} segments={} tookMs={}",
          audioAssetId,
          audio.length,
          result.segments().size(),
          System.currentTimeMillis() - t);
      return result;
    } catch (WhisperTranscriptionClient.TranscriptionException e) {
      log.warn(
          "transcription failed audioAssetId={} tookMs={}",
          audioAssetId,
          System.currentTimeMillis() - t,
          e);
      throw new BusinessException(ErrorCode.CHARTING_TRANSCRIPTION_FAILED);
    }
  }

  static String extensionOf(String mimeType) {
    return switch (mimeType) {
      case "audio/wav", "audio/x-wav", "audio/wave" -> "wav";
      case "audio/mpeg" -> "mp3";
      case "audio/webm" -> "webm";
      case "audio/ogg" -> "ogg";
      default -> "m4a"; // audio/mp4, audio/m4a, audio/aac
    };
  }
}
