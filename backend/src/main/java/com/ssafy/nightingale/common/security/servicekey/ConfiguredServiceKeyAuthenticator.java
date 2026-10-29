package com.ssafy.nightingale.common.security.servicekey;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** {@code nightingale.security.service-keys}에 등록된 서비스별 키를 검증한다. */
public final class ConfiguredServiceKeyAuthenticator implements ServiceAuthenticator {

  public static final String SERVICE_KEY_HEADER = "X-Service-Key";

  private final Map<String, byte[]> keysByService;

  public ConfiguredServiceKeyAuthenticator(Map<String, String> configuredKeys) {
    this.keysByService = validateAndEncode(configuredKeys);
  }

  @Override
  public Optional<ServicePrincipal> authenticate(HttpServletRequest request) {
    String presentedKey = request.getHeader(SERVICE_KEY_HEADER);
    if (presentedKey == null || presentedKey.isBlank()) {
      return Optional.empty();
    }

    byte[] presentedBytes = presentedKey.getBytes(StandardCharsets.UTF_8);
    ServicePrincipal matched = null;
    for (Map.Entry<String, byte[]> entry : keysByService.entrySet()) {
      if (MessageDigest.isEqual(presentedBytes, entry.getValue())) {
        matched = new ServicePrincipal(entry.getKey());
      }
    }
    return Optional.ofNullable(matched);
  }

  private static Map<String, byte[]> validateAndEncode(Map<String, String> configuredKeys) {
    Map<String, byte[]> encoded = new LinkedHashMap<>();
    Set<String> uniqueKeys = new HashSet<>();

    for (Map.Entry<String, String> entry : configuredKeys.entrySet()) {
      String serviceId = entry.getKey();
      String key = entry.getValue();
      if (serviceId == null || serviceId.isBlank()) {
        throw new IllegalStateException("서비스 키의 서비스 ID는 비어 있을 수 없습니다.");
      }
      if (key == null || key.isBlank()) {
        throw new IllegalStateException(serviceId + " 서비스 키가 설정되지 않았습니다.");
      }
      if (!uniqueKeys.add(key)) {
        throw new IllegalStateException("서로 다른 서비스에 동일한 서비스 키를 사용할 수 없습니다.");
      }
      encoded.put(serviceId, key.getBytes(StandardCharsets.UTF_8));
    }

    return Map.copyOf(encoded);
  }
}
