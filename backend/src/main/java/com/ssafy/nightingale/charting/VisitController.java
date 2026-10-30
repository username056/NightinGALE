package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.VisitEndRequest;
import com.ssafy.nightingale.charting.dto.VisitEndResponse;
import com.ssafy.nightingale.charting.dto.VisitStartRequest;
import com.ssafy.nightingale.charting.dto.VisitStartResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * VIS-01 방문 시작·종료(앱).
 *
 * <p>저장, 열린 방문 중복 검사, 태그 → 환자 매핑, 경보 도착 기록, 30분 자동 종료는 ERD 확정 후 구현한다(S15P31C101-424). 지금은 요청 검증 후
 * 예시 형태의 응답만 돌려준다.
 */
@Tag(name = "방문", description = "VIS 방문 시작·종료")
@RestController
@RequestMapping("/api/visits")
public class VisitController {

  @Operation(summary = "VIS-01 방문 시작", description = "권한: NURSE. 간호사당 열린 방문은 1개.")
  @ApiResponse(responseCode = "201", description = "방문 시작됨")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public VisitStartResponse start(@Valid @RequestBody VisitStartRequest request) {
    return new VisitStartResponse(UUID.randomUUID(), null);
  }

  @Operation(summary = "VIS-01 방문 종료", description = "권한: NURSE. 방문한 간호사 본인만.")
  @ApiResponse(responseCode = "200", description = "방문 종료됨")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping("/{visitId}/end")
  public VisitEndResponse end(
      @PathVariable UUID visitId, @Valid @RequestBody VisitEndRequest request) {
    return new VisitEndResponse(visitId, null);
  }
}
