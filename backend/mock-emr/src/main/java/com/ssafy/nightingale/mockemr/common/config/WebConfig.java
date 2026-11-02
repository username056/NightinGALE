package com.ssafy.nightingale.mockemr.common.config;

import com.ssafy.nightingale.mockemr.common.security.ApiKeyInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 간호기록 경로에만 키 확인을 건다. 다른 API 는 내부망 전용이라 인증이 없다. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

  private final ApiKeyInterceptor apiKeyInterceptor;

  public WebConfig(ApiKeyInterceptor apiKeyInterceptor) {
    this.apiKeyInterceptor = apiKeyInterceptor;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(apiKeyInterceptor).addPathPatterns("/emr/nursing-records");
  }
}
