package com.ssafy.nightingale.mockemr;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 화면 주소. HTML 은 static/ 에 있고, 브라우저에서 API 를 불러 그린다. */
@SpringBootTest
class PageTest {

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
  }

  @Test
  void rootOpensPatientList() throws Exception {
    mockMvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
  }

  @Test
  void patientPathOpensPatientPage() throws Exception {
    mockMvc
        .perform(get("/patients/P-0003"))
        .andExpect(status().isOk())
        .andExpect(forwardedUrl("/patient.html"));
  }

  @Test
  void pageFilesAreServed() throws Exception {
    mockMvc
        .perform(get("/patient.html"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("MockEmr.patientPage()")));
    mockMvc
        .perform(get("/app.js"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("function listPage")));
  }
}
