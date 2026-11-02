package com.ssafy.nightingale.mockemr.page;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Mock EMR 화면. 화면은 {@code static/} 의 HTML 이고, 열리면 API 를 불러 그린다. 명단({@code /})은 {@code index.html} 이
 * 바로 열리고, 환자 화면은 주소의 환자 ID 를 자바스크립트가 읽는다.
 */
@Hidden
@Controller
public class PageController {

  @GetMapping("/patients/{emrPatientId}")
  public String patient() {
    return "forward:/patient.html";
  }
}
