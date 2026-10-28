package com.ssafy.nightingale.mockemr.common.error;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 모든 오류를 ProblemDetail + {@code code} 로 맞춘다. 도메인 오류는 {@link MockEmrException} 이 code 를 들고 오고,
 * Spring 이 만드는 400(본문 없음, 필수 파라미터 없음, 검증 실패)에는 {@code VALIDATION_FAILED} 를 붙인다.
 *
 * <p>400 의 detail 은 Spring 기본 영어 문구 대신 무엇이 틀렸는지 한국어로 적는다(명세 "에러 코드": detail 에 이유).
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  static final String CODE = "code";

  /** {@code @Valid @RequestBody} 검증 실패. 예) 빈 loginId */
  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ex.getBody().setDetail(joinMessages(ex.getAllErrors()));
    return super.handleMethodArgumentNotValid(ex, headers, status, request);
  }

  /** 파라미터 검증 실패. 예) {@code wardId=} 처럼 빈 값 */
  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ex.getBody().setDetail(joinMessages(ex.getAllErrors()));
    return super.handleHandlerMethodValidationException(ex, headers, status, request);
  }

  /** 필수 파라미터가 아예 없음. 예) {@code wardId} 없이 명단 요청 */
  @Override
  protected ResponseEntity<Object> handleMissingServletRequestParameter(
      MissingServletRequestParameterException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ex.getBody().setDetail(ex.getParameterName() + " 파라미터가 필요합니다.");
    return super.handleMissingServletRequestParameter(ex, headers, status, request);
  }

  /** 본문이 없거나 JSON 이 아님 */
  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail body =
        createProblemDetail(ex, status, "요청 본문이 비었거나 JSON 형식이 아닙니다.", null, null, request);
    return handleExceptionInternal(ex, body, headers, status, request);
  }

  @Override
  protected ResponseEntity<Object> createResponseEntity(
      Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
    if (body instanceof ProblemDetail problem
        && statusCode.value() == HttpStatus.BAD_REQUEST.value()
        && !hasCode(problem)) {
      problem.setProperty(CODE, ErrorCode.VALIDATION_FAILED.name());
    }
    return super.createResponseEntity(body, headers, statusCode, request);
  }

  private static boolean hasCode(ProblemDetail problem) {
    Map<String, Object> properties = problem.getProperties();
    return properties != null && properties.containsKey(CODE);
  }

  // 검증기는 위반 순서를 보장하지 않아 정렬해서 매번 같은 문구가 나오게 한다
  private static String joinMessages(List<? extends MessageSourceResolvable> errors) {
    return errors.stream()
        .map(MessageSourceResolvable::getDefaultMessage)
        .filter(Objects::nonNull)
        .distinct()
        .sorted()
        .collect(Collectors.joining(" "));
  }
}
