package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.dto.CaptureCreateResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * CHT-01 구술 접수(앱).
 *
 * <p>저장, 환자 식별(CHT-02), 초안 생성(CHT-04)은 ERD 확정 후 구현한다(S15P31C101-424). 지금은 요청 검증 후 접수 ID 만 돌려준다.
 */
@Tag(name = "차팅", description = "CHT 구술 접수")
@RestController
@RequestMapping("/api/captures")
public class CaptureController {

  @Operation(
      summary = "CHT-01 구술 접수",
      description = "권한: NURSE. 백엔드가 발급한 audioAssetId와 STT·화자 분리를 마친 시간순 발화를 받는다.")
  @ApiResponse(responseCode = "202", description = "접수됨. 초안은 비동기로 만든다")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  public CaptureCreateResponse create(@Valid @RequestBody CaptureCreateRequest request) {
    return new CaptureCreateResponse(UUID.randomUUID());
  }
}
