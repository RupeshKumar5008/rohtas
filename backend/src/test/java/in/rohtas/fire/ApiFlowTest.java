package in.rohtas.fire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import java.util.List;
import static org.mockito.Mockito.*;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:fire;DB_CLOSE_DELAY=-1","spring.datasource.driverClassName=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=","spring.jpa.hibernate.ddl-auto=create-drop","app.demo-mode=true"})
@AutoConfigureMockMvc
class ApiFlowTest {
 @Autowired MockMvc mvc;
 @Autowired OfficerRepo officers;
 @Autowired PasswordEncoder encoder;
 @Autowired ReportRepo reports;
 @Autowired HistoryRepo history;
 @Autowired ReportVerificationHistoryRepo verificationHistory;
 @Autowired SmokeObservationRepo observations;
 @Autowired FarmerAlertRepo alerts;
 @Autowired FarmerAlertSubscriptionRepo subscriptions;
 @MockBean ExpoPushGateway push;
 @BeforeEach void clearRateLimits(){ApiController.RATE.clear();reset(push);}
 final String payload="{\"phone\":\"9876543210\",\"village\":\"Kargahar\",\"landmark\":\"Canal\",\"description\":\"Fire near wheat field\",\"latitude\":25.0,\"longitude\":84.0}";

 @Test void villagesArePublic() throws Exception {
  mvc.perform(get("/api/villages")).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
 }

 @Test void sameIdempotencyKeyReturnsOneReportAndSameReceipt() throws Exception {
  String key="idempotency-test-key-0001";
  long before=reports.count();
  String first=mvc.perform(post("/api/reports").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(payload))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.demoMode").value(true)).andReturn().getResponse().getContentAsString();
  String retry=mvc.perform(post("/api/reports").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(payload))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  JsonNode a=new ObjectMapper().readTree(first),b=new ObjectMapper().readTree(retry);
  org.junit.jupiter.api.Assertions.assertEquals(a.get("reference").asText(),b.get("reference").asText());
  org.junit.jupiter.api.Assertions.assertEquals(a.get("residentToken").asText(),b.get("residentToken").asText());
  org.junit.jupiter.api.Assertions.assertEquals(before+1,reports.count());
 }

 @Test void reusingKeyForEditedReportIsRejected() throws Exception {
  String key="idempotency-test-key-0002";
  mvc.perform(post("/api/reports").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isCreated());
  mvc.perform(post("/api/reports").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(payload.replace("Canal","School")))
   .andExpect(status().isConflict()).andExpect(jsonPath("$.error").exists());
 }

 @Test void idempotencyKeyIsRequired() throws Exception {
  mvc.perform(post("/api/reports").contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").exists());
 }

 @Test void residentCanTrackAndOfficerCanUpdateStatus() throws Exception {
  officers.save(new Officer("testadmin",encoder.encode("very-long-test-password"),Role.ADMIN,"Test Admin",false));
  String created=mvc.perform(post("/api/reports").header("Idempotency-Key","report-flow-test-key-0001").contentType(MediaType.APPLICATION_JSON).content(payload))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.demoMode").value(true)).andReturn().getResponse().getContentAsString();
  var json=new ObjectMapper().readTree(created);String ref=json.get("reference").asText(),token=json.get("residentToken").asText();
  mvc.perform(get("/api/reports/"+ref).header("X-Resident-Token",token)).andExpect(status().isOk()).andExpect(jsonPath("$.phoneVerified").value(false)).andExpect(jsonPath("$.history[0].status").value("SENT"));
  mvc.perform(get("/api/reports/"+ref).header("X-Resident-Token","wrong-token")).andExpect(status().isNotFound());
  mvc.perform(patch("/api/officer/reports/"+ref+"/status").with(httpBasic("testadmin","very-long-test-password")).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));
  mvc.perform(patch("/api/officer/reports/"+ref+"/status").with(httpBasic("testadmin","very-long-test-password")).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"TEAM_SENT\",\"note\":\"Crew dispatched by authorized officer\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TEAM_SENT"));
  mvc.perform(get("/api/reports/"+ref).header("X-Resident-Token",token)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TEAM_SENT"));
  reports.deleteAll();history.deleteAll();officers.deleteAll();
 }

 @Test void invalidCredentialsCannotAccessOfficerDashboard() throws Exception {
  mvc.perform(get("/api/officer/reports").with(httpBasic("nobody","wrong"))).andExpect(status().isUnauthorized());
 }

 @Test void regularOfficerCannotManageAdminAccounts() throws Exception {
  officers.save(new Officer("regular",encoder.encode("very-long-test-password"),Role.OFFICER,"Regular Officer",false));
  mvc.perform(get("/api/admin/officers").with(httpBasic("regular","very-long-test-password"))).andExpect(status().isForbidden());
  officers.deleteAll();
 }

 @Test void smokeObservationIsPrivateSafeAndNeverConfirmsReport() throws Exception {
  String raw=report("smoke-observation-key-0001"); JsonNode j=new ObjectMapper().readTree(raw);String ref=j.get("reference").asText(),token=j.get("residentToken").asText();
  mvc.perform(post("/api/reports/"+ref+"/observations").header("X-Resident-Token",token).contentType(MediaType.APPLICATION_JSON).content("{\"inSafePlace\":true}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.recorded").value(true)).andExpect(jsonPath("$.verification").value("UNVERIFIED"));
  mvc.perform(get("/api/reports/"+ref).header("X-Resident-Token",token)).andExpect(status().isOk()).andExpect(jsonPath("$.verification").value("UNVERIFIED"));
  mvc.perform(post("/api/reports/"+ref+"/observations").header("X-Resident-Token",token).contentType(MediaType.APPLICATION_JSON).content("{\"inSafePlace\":false}" )).andExpect(status().isBadRequest());
 }

 @Test void onlyDesignatedCoordinatorCanVerifyAndHistoryNamesActor() throws Exception {
  officers.save(new Officer("plain-officer",encoder.encode("very-long-test-password"),Role.OFFICER,"Plain Officer",false));
  Officer named=new Officer("named-coordinator",encoder.encode("very-long-test-password"),Role.OFFICER,"Named Coordinator",false);named.alertCoordinator=true;officers.save(named);
  JsonNode report=new ObjectMapper().readTree(report("verify-report-key-000001"));String ref=report.get("reference").asText();
  mvc.perform(patch("/api/officer/reports/"+ref+"/verification").with(httpBasic("plain-officer","very-long-test-password")).contentType(MediaType.APPLICATION_JSON).content("{\"verification\":\"CONFIRMED\"}" )).andExpect(status().isForbidden());
  mvc.perform(patch("/api/officer/reports/"+ref+"/verification").with(httpBasic("named-coordinator","very-long-test-password")).contentType(MediaType.APPLICATION_JSON).content("{\"verification\":\"CONFIRMED\",\"note\":\"Checked from a safe distance\"}" )).andExpect(status().isOk()).andExpect(jsonPath("$.verification").value("CONFIRMED"));
  org.junit.jupiter.api.Assertions.assertTrue(verificationHistory.findAll().stream().anyMatch(h->h.officerName.equals("Named Coordinator")));
 }

 @Test void demoAlertsAcceptOnlyTestDevicesAndCoordinatorSendsBroadVillageWarning() throws Exception {
  when(push.send(anyList(),anyMap(),anyString(),anyString(),anyLong(),anyInt())).thenAnswer(inv->{List<FarmerAlertDelivery> rows=inv.getArgument(0);return rows.stream().map(x->new ExpoTicket("EXPO_ACCEPTED","ticket-test")).toList();});
  Officer coordinator=new Officer("alert-coord",encoder.encode("very-long-test-password"),Role.OFFICER,"Alert Coordinator",false);coordinator.alertCoordinator=true;officers.save(coordinator);
  JsonNode report=new ObjectMapper().readTree(report("alert-report-key-000001"));String ref=report.get("reference").asText();
  mvc.perform(post("/api/alerts/subscription").contentType(MediaType.APPLICATION_JSON).content("{\"expoPushToken\":\"ExpoPushToken[abcdefghijk123456]\",\"village\":\"Kargahar\",\"testUser\":false}" )).andExpect(status().isBadRequest());
  mvc.perform(post("/api/alerts/subscription").contentType(MediaType.APPLICATION_JSON).content("{\"expoPushToken\":\"ExpoPushToken[abcdefghijk123456]\",\"village\":\"Kargahar\",\"testUser\":true}" )).andExpect(status().isOk());
  mvc.perform(post("/api/officer/reports/"+ref+"/alerts").with(httpBasic("alert-coord","very-long-test-password")).contentType(MediaType.APPLICATION_JSON).content("{\"targetVillages\":[\"Kargahar\"]}" )).andExpect(status().isCreated()).andExpect(jsonPath("$.expoAccepted").value(1)).andExpect(jsonPath("$.demoMode").value(true));
  FarmerAlert alert=alerts.findByReportReference(ref).orElseThrow();org.junit.jupiter.api.Assertions.assertEquals(FarmerAlertState.ACTIVE,alert.state);
  mvc.perform(post("/api/alerts/"+alert.id+"/observations").header("X-Farmer-Push-Token","ExpoPushToken[abcdefghijk123456]").contentType(MediaType.APPLICATION_JSON).content("{\"inSafePlace\":true}" )).andExpect(status().isOk()).andExpect(jsonPath("$.verification").value("UNVERIFIED"));
  mvc.perform(get("/api/officer/reports").with(httpBasic("alert-coord","very-long-test-password"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].verificationHistory").exists());
  org.junit.jupiter.api.Assertions.assertEquals(VerificationState.UNVERIFIED,reports.findAllByOrderByCreatedAtDesc().stream().filter(r->r.reference.equals(ref)).findFirst().orElseThrow().verification);
  mvc.perform(post("/api/officer/alerts/"+alert.id+"/correction").with(httpBasic("alert-coord","very-long-test-password")).contentType(MediaType.APPLICATION_JSON).content("{\"broadArea\":\"Purahara Barahari\"}" )).andExpect(status().isOk());
  mvc.perform(post("/api/officer/alerts/"+alert.id+"/cancel").with(httpBasic("alert-coord","very-long-test-password"))).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CANCELLED"));
 }

 String report(String key)throws Exception{return mvc.perform(post("/api/reports").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();}
}
