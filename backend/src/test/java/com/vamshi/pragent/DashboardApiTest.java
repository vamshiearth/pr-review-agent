
package com.vamshi.pragent;
import org.junit.jupiter.api.Test; import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest; import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties = {
  "spring.datasource.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1",
  "spring.datasource.driver-class-name=org.h2.Driver",
  "spring.datasource.username=sa",
  "spring.datasource.password=",
  "spring.jpa.hibernate.ddl-auto=create-drop",
  "spring.flyway.enabled=false"
}) @AutoConfigureMockMvc @ActiveProfiles("test")
class DashboardApiTest {
  @Autowired MockMvc mvc;
  @Test void healthAndStatsRespond() throws Exception {
    mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ok"));
    mvc.perform(get("/api/stats")).andExpect(status().isOk()).andExpect(jsonPath("$.totalReviews").value(0));
    mvc.perform(get("/api/reviews")).andExpect(status().isOk()); }
  @Test void webhookRejectsBadSignature() throws Exception {
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/webhooks/github")
      .header("X-Hub-Signature-256","sha256=deadbeef").header("X-GitHub-Event","ping").header("X-GitHub-Delivery","d1")
      .contentType("application/json").content("{}")).andExpect(status().isUnauthorized()); }
}
