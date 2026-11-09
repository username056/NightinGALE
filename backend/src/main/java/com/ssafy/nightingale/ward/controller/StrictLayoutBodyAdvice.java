package com.ssafy.nightingale.ward.controller;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdvice;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * 병동 배치 등록·설정값 변경 본문에서 모르는 키를 400 으로 거절한다.
 *
 * <p>전역 JSON 설정은 모르는 키를 무시해서, 키 오타(예: mapTransfrom)가 있으면 그 값이 조용히 빠진 채 저장된다. 배치는 위치 판정과 경보 기준을 바로
 * 바꾸므로 이 두 본문만 같은 매퍼에 {@code FAIL_ON_UNKNOWN_PROPERTIES} 만 켜서 한 번 더 읽어 본다. 무시할 키는 DTO 의
 * {@code @JsonIgnoreProperties}(공통 도면의 {@code _comment})뿐이다. 그 밖의 형식 오류는 원래 읽기가 알린다.
 */
@ControllerAdvice(assignableTypes = WardController.class)
@RequiredArgsConstructor
public class StrictLayoutBodyAdvice implements RequestBodyAdvice {

  private static final Set<Type> STRICT_TYPES = Set.of(LayoutDocument.class, LayoutSettings.class);

  private final ObjectMapper objectMapper;

  @Override
  public boolean supports(
      MethodParameter methodParameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    return STRICT_TYPES.contains(targetType);
  }

  @Override
  public HttpInputMessage beforeBodyRead(
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType)
      throws IOException {
    byte[] body = inputMessage.getBody().readAllBytes();
    try {
      objectMapper
          .readerFor((Class<?>) targetType)
          .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .readValue(body);
    } catch (UnrecognizedPropertyException e) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, List.of("모르는 키입니다: " + pathOf(e)));
    } catch (JacksonException e) {
      // 형식 오류는 원래 읽기에서 같은 400 으로 알린다
    }
    return new HttpInputMessage() {
      @Override
      public InputStream getBody() {
        return new ByteArrayInputStream(body);
      }

      @Override
      public HttpHeaders getHeaders() {
        return inputMessage.getHeaders();
      }
    };
  }

  @Override
  public Object afterBodyRead(
      Object body,
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    return body;
  }

  @Override
  public Object handleEmptyBody(
      Object body,
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    return body;
  }

  /** 예: {@code zones[0].lable} */
  private static String pathOf(UnrecognizedPropertyException e) {
    StringBuilder path = new StringBuilder();
    for (JacksonException.Reference reference : e.getPath()) {
      if (reference.getPropertyName() != null) {
        path.append(path.isEmpty() ? "" : ".").append(reference.getPropertyName());
      } else {
        path.append('[').append(reference.getIndex()).append(']');
      }
    }
    return path.isEmpty() ? e.getPropertyName() : path.toString();
  }
}
