package com.ssafy.nightingale.ward.service;

import com.ssafy.nightingale.ward.domain.Ward;
import com.ssafy.nightingale.ward.repository.WardRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 병동 조회. 다른 도메인은 EMR 병동 코드(예: ward-3)를 들고 다니고, DB 에 저장할 때만 여기서 내부 ID 로 바꾼다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WardService {

  private final WardRepository wardRepository;

  /**
   * 병동 코드를 내부 ID 로 바꾼다.
   *
   * <p>모르는 코드, null, 빈 문자열이면 예외 대신 빈 값을 돌려준다. 경보처럼 버리면 안 되는 데이터는 부르는 쪽이 병동 없이 저장하고 경고 로그를 남긴다.
   */
  public Optional<UUID> idOf(String code) {
    if (code == null || code.isBlank()) {
      return Optional.empty();
    }
    return wardRepository.findByCode(code).map(Ward::getId);
  }

  /** 내부 ID 를 병동 코드로 바꾼다. DB 에서 읽은 {@code ward_id}(예: 장치의 병동)로 실시간 알림을 보낼 때 쓴다. null 이면 빈 값 */
  public Optional<String> codeOf(UUID id) {
    if (id == null) {
      return Optional.empty();
    }
    return wardRepository.findById(id).map(Ward::getCode);
  }

  /** 모든 병동의 내부 ID → 코드. 여러 장치의 병동 코드를 한 번에 바꿀 때 쓴다 */
  public Map<UUID, String> codesById() {
    return wardRepository.findAll().stream().collect(Collectors.toMap(Ward::getId, Ward::getCode));
  }
}
