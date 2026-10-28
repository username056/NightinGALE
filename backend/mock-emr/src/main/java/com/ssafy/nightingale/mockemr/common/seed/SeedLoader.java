package com.ssafy.nightingale.mockemr.common.seed;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.core.io.Resource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** 시드 JSON(배열)을 읽어 키별 맵으로 만든다. 못 읽거나 키가 겹치면 예외를 던져 기동을 멈춘다. */
public final class SeedLoader {

  private SeedLoader() {}

  /**
   * @param name 오류 문구에 쓸 시드 이름. 예) "환자 시드"
   * @param key 겹치면 안 되는 값. 예) {@code Patient::emrPatientId}
   * @return 시드 파일 순서를 지킨 맵
   */
  public static <T> Map<String, T> load(
      Resource seed,
      ObjectMapper objectMapper,
      TypeReference<List<T>> type,
      Function<T, String> key,
      String name) {
    Map<String, T> map = new LinkedHashMap<>();
    for (T item : read(seed, objectMapper, type, name)) {
      String k = key.apply(item);
      if (map.putIfAbsent(k, item) != null) {
        throw new IllegalStateException(name + "에 같은 키가 두 번 있습니다: " + k);
      }
    }
    return map;
  }

  private static <T> List<T> read(
      Resource seed, ObjectMapper objectMapper, TypeReference<List<T>> type, String name) {
    try (InputStream in = seed.getInputStream()) {
      return objectMapper.readValue(in, type);
    } catch (IOException e) {
      throw new UncheckedIOException(name + "를 읽을 수 없습니다: " + seed, e);
    }
  }
}
