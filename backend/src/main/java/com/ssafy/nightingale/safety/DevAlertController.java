package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.safety.dto.DevAlertCreateRequest;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 개발용 경보 생성
 *
 * <ul>
 *   <li>낙상 쪽 호출 없이 경보 생성. 앱·웹의 경보 수신·확인 화면 연동 확인용
 *   <li>{@code nightingale.dev.enabled=true}(local·test)에서만 열림
 *   <li>재생 도구 서비스 키로 호출({@code DevConfig})
 * </ul>
 */
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev/alerts")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevAlertController {

  private final AlertService alertService;

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public CreatedAlert create(@Valid @RequestBody DevAlertCreateRequest request) {
    return alertService.createAlert(request.toCommand(Instant.now()));
  }
}
