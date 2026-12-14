package in.rohtas.fire;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api")
class AlertController {
    private final ReportRepo reports;
    private final HistoryRepo history;
    private final ReportVerificationHistoryRepo verificationHistory;
    private final SmokeObservationRepo observations;
    private final OfficerRepo officers;
    private final VillageRepo villages;
    private final FarmerAlertSubscriptionRepo subscriptions;
    private final FarmerAlertRepo alerts;
    private final FarmerAlertTargetRepo targets;
    private final FarmerAlertDeliveryRepo deliveries;
    private final FarmerAlertHistoryRepo alertHistory;
    private final ExpoPushGateway push;
    @Value("${app.demo-mode:true}") boolean demoMode;

    private static final ConcurrentHashMap<String, Instant> OBSERVATION_RATE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Instant> ALERT_RATE = new ConcurrentHashMap<>();

    AlertController(ReportRepo reports, HistoryRepo history, ReportVerificationHistoryRepo verificationHistory,
                    SmokeObservationRepo observations, OfficerRepo officers, VillageRepo villages,
                    FarmerAlertSubscriptionRepo subscriptions, FarmerAlertRepo alerts, FarmerAlertTargetRepo targets,
                    FarmerAlertDeliveryRepo deliveries, FarmerAlertHistoryRepo alertHistory, ExpoPushGateway push) {
        this.reports=reports; this.history=history; this.verificationHistory=verificationHistory; this.observations=observations;
        this.officers=officers; this.villages=villages; this.subscriptions=subscriptions; this.alerts=alerts;
        this.targets=targets; this.deliveries=deliveries; this.alertHistory=alertHistory; this.push=push;
    }

    record SubscriptionInput(@NotBlank @Size(max=256) String expoPushToken,
                             @NotBlank @Size(max=100) String village, boolean testUser) {}
    record DeleteSubscription(@NotBlank @Size(max=256) String expoPushToken) {}
    record SafeObservation(@NotNull Boolean inSafePlace) {}
    record VerificationChange(@NotNull VerificationState verification, @Size(max=300) String note) {}
    record CreateAlert(@NotEmpty @Size(max=30) List<@NotBlank @Size(max=100) String> targetVillages) {}
    record CorrectAlert(@NotBlank @Size(max=100) String broadArea) {}
    record AlertActionResult(long alertId, String state, int recipients, int expoAccepted, int failed,
                             boolean demoMode, String message) {}

    @PostMapping("/alerts/subscription")
    ResponseEntity<?> subscribe(@Valid @RequestBody SubscriptionInput input) {
        String token=input.expoPushToken().trim();
        if (!token.matches("^(ExponentPushToken|ExpoPushToken)\\[[A-Za-z0-9._-]{8,220}]$"))
            return ResponseEntity.badRequest().body(Map.of("error","The push token is not a valid Expo device token."));
        if (demoMode && !input.testUser())
            return ResponseEntity.badRequest().body(Map.of("error","Demo mode accepts test devices only."));
        if (villages.findByNameIgnoreCaseAndActiveTrue(input.village().trim()).isEmpty())
            return ResponseEntity.badRequest().body(Map.of("error","Choose an active village."));
        FarmerAlertSubscription subscription=subscriptions.findByExpoPushToken(token).orElseGet(FarmerAlertSubscription::new);
        subscription.expoPushToken=token; subscription.village=input.village().trim(); subscription.active=true;
        subscription.testUser=input.testUser(); subscription.updatedAt=Instant.now();
        subscriptions.save(subscription);
        return ResponseEntity.ok(Map.of("registered",true,"village",subscription.village,"demoMode",demoMode,
            "message",demoMode?"Registered for DEMO TEST alerts only. No help will be sent. Call 112.":"Nearby safety alerts are enabled."));
    }

    @DeleteMapping("/alerts/subscription")
    ResponseEntity<?> unsubscribe(@Valid @RequestBody DeleteSubscription input) {
        FarmerAlertSubscription subscription=subscriptions.findByExpoPushToken(input.expoPushToken().trim()).orElse(null);
        if (subscription != null) {
            deliveries.deleteBySubscriptionId(subscription.id);
            subscriptions.delete(subscription);
        }
        return ResponseEntity.ok(Map.of("deleted",true));
    }

    @PostMapping("/reports/{ref}/observations")
    ResponseEntity<?> observeSmoke(@PathVariable String ref,
            @RequestHeader(value="X-Resident-Token",required=false) String token,
            @Valid @RequestBody SafeObservation input) {
        if (token==null || token.isBlank()) return ResponseEntity.status(401).body(Map.of("error","Use your private report token."));
        if (!Boolean.TRUE.equals(input.inSafePlace())) return ResponseEntity.badRequest().body(Map.of("error","Only submit an observation from a safe place. Never approach a fire."));
        FireReport report=reports.findByReferenceAndResidentToken(ref,token).orElse(null);
        if (report==null) return ResponseEntity.status(404).body(Map.of("error","Report not found."));
        if (report.status==ReportStatus.CLOSED || report.status==ReportStatus.FALSE_DUPLICATE)
            return ResponseEntity.status(409).body(Map.of("error","This report is closed."));
        String hash=ApiController.sha256(token), key=ref+":"+hash; Instant now=Instant.now();
        if (observations.existsByReportIdAndResidentTokenHash(report.id,hash))
            return ResponseEntity.ok(Map.of("recorded",true,"verification",report.verification.name(),"message","Your earlier observation is already recorded. It does not confirm the fire. Stay away; call 112 in an emergency."));
        Instant previous=OBSERVATION_RATE.putIfAbsent(key,now);
        if (previous!=null && previous.isAfter(now.minusSeconds(900)))
            return ResponseEntity.status(429).body(Map.of("error","One safe smoke observation per report is allowed every 15 minutes."));
        if (previous!=null) OBSERVATION_RATE.replace(key,previous,now);
        try { observations.saveAndFlush(new SmokeObservation(report.id,hash)); }
        catch (DataIntegrityViolationException ignored) { }
        return ResponseEntity.ok(Map.of("recorded",true,"verification",report.verification.name(),"message","Observation recorded for officer review. It does not confirm the fire. Stay away; call 112 in an emergency."));
    }

    @PostMapping("/alerts/{id}/observations")
    ResponseEntity<?> observeAlertSmoke(@PathVariable Long id,
            @RequestHeader(value="X-Farmer-Push-Token",required=false) String token,
            @Valid @RequestBody SafeObservation input) {
        if(token==null||token.isBlank())return ResponseEntity.status(401).body(Map.of("error","Opt in to village alerts on this device before sending a sighting."));
        if(!Boolean.TRUE.equals(input.inSafePlace()))return ResponseEntity.badRequest().body(Map.of("error","Only submit an observation from a safe place. Never approach a fire."));
        FarmerAlertSubscription sub=subscriptions.findByExpoPushToken(token).orElse(null);
        FarmerAlert alert=alerts.findById(id).orElse(null);
        if(sub==null||!sub.active||alert==null||alert.state!=FarmerAlertState.ACTIVE||
                targets.findByAlertIdOrderByVillageAsc(id).stream().noneMatch(t->t.village.equalsIgnoreCase(sub.village))||
                (demoMode&&!sub.testUser))return ResponseEntity.status(404).body(Map.of("error","Active alert not found for this opted-in village device."));
        FireReport report=reports.findAllByOrderByCreatedAtDesc().stream().filter(r->r.reference.equals(alert.reportReference)).findFirst().orElse(null);
        if(report==null)return ResponseEntity.notFound().build();
        String hash=ApiController.sha256(token),key=report.reference+":"+hash;Instant now=Instant.now();
        if(observations.existsByReportIdAndResidentTokenHash(report.id,hash))return ResponseEntity.ok(Map.of("recorded",true,"verification",report.verification.name(),"message","Your earlier sighting is already recorded. It does not confirm the fire. Stay away; call 112 in an emergency."));
        Instant previous=OBSERVATION_RATE.putIfAbsent(key,now);
        if(previous!=null&&previous.isAfter(now.minusSeconds(900)))return ResponseEntity.status(429).body(Map.of("error","One safe sighting per alert is allowed every 15 minutes."));
        if(previous!=null)OBSERVATION_RATE.replace(key,previous,now);
        try{observations.saveAndFlush(new SmokeObservation(report.id,hash));}catch(DataIntegrityViolationException ignored){}
        return ResponseEntity.ok(Map.of("recorded",true,"verification",report.verification.name(),"message","Sighting recorded for coordinator review. It does not confirm the fire. Stay away; call 112 in an emergency."));
    }

    @PreAuthorize("hasAnyAuthority('OFFICER','ADMIN')")
    @PatchMapping("/officer/reports/{ref}/verification")
    ResponseEntity<?> verify(@PathVariable String ref,@Valid @RequestBody VerificationChange change,Authentication auth) {
        Officer actor=coordinator(auth,true); if(actor==null)return ResponseEntity.status(403).body(Map.of("error","Only an active, designated coordinator can change verification."));
        FireReport report=reports.findAllByOrderByCreatedAtDesc().stream().filter(r->r.reference.equals(ref)).findFirst().orElse(null);
        if(report==null)return ResponseEntity.notFound().build();
        report.verification=change.verification();report.updatedAt=Instant.now();reports.save(report);
        verificationHistory.save(new ReportVerificationHistory(report.id,report.verification,actor));
        history.save(new ReportHistory(report.id,report.status.name(),"Verification changed to "+report.verification.name()+"."+(change.note()==null||change.note().isBlank()?"":" "+change.note().trim()),actor.username));
        return ResponseEntity.ok(Map.of("reference",report.reference,"status",report.status.name(),"verification",report.verification.name(),"officerName",actor.displayName,"verifiedAt",Instant.now().toString()));
    }

    @PreAuthorize("hasAnyAuthority('OFFICER','ADMIN')")
    @PostMapping("/officer/reports/{ref}/alerts")
    ResponseEntity<?> createAlert(@PathVariable String ref,@Valid @RequestBody CreateAlert input,Authentication auth) {
        Officer actor=coordinator(auth,true);if(actor==null)return ResponseEntity.status(403).body(Map.of("error","Only an active, designated alert coordinator can send farmer alerts."));
        Instant now=Instant.now();Instant last=ALERT_RATE.put(actor.username,now);
        if(last!=null&&last.isAfter(now.minusSeconds(30))){ALERT_RATE.put(actor.username,last);return ResponseEntity.status(429).body(Map.of("error","Wait 30 seconds before sending another alert."));}
        FireReport report=reports.findAllByOrderByCreatedAtDesc().stream().filter(r->r.reference.equals(ref)).findFirst().orElse(null);
        if(report==null)return ResponseEntity.notFound().build();
        if(report.verification!=VerificationState.UNVERIFIED)return ResponseEntity.status(409).body(Map.of("error","Only an unverified report can start an Unverified report warning."));
        if(report.status==ReportStatus.CLOSED||report.status==ReportStatus.FALSE_DUPLICATE)return ResponseEntity.status(409).body(Map.of("error","This report is closed."));
        if(alerts.findByReportReference(ref).isPresent())return ResponseEntity.status(409).body(Map.of("error","A warning already exists for this report. Correct or cancel that warning."));
        LinkedHashSet<String> selected=new LinkedHashSet<>();
        for(String village:input.targetVillages()){
            String clean=village.trim();
            if(villages.findByNameIgnoreCaseAndActiveTrue(clean).isEmpty())return ResponseEntity.badRequest().body(Map.of("error","Every selected village must be active."));
            selected.add(villages.findByNameIgnoreCaseAndActiveTrue(clean).orElseThrow().name);
        }
        boolean includesReportedVillage=selected.stream().anyMatch(v->v.equalsIgnoreCase(report.village));
        if(!includesReportedVillage)return ResponseEntity.badRequest().body(Map.of("error","Include the report's village in the warning area."));
        List<FarmerAlertSubscription> recipients=subscriptions.findByVillageInAndActiveTrue(selected).stream()
            .filter(s->s.expoPushToken!=null&&!s.expoPushToken.isBlank()).filter(s->!demoMode||s.testUser).toList();
        if(recipients.isEmpty())return ResponseEntity.status(409).body(Map.of("error",demoMode?"No opted-in DEMO TEST devices are registered in those villages.":"No opted-in devices are registered in those villages."));
        FarmerAlert alert=alerts.save(new FarmerAlert(ref,report.village,actor.displayName));
        targets.saveAll(selected.stream().map(v->new FarmerAlertTarget(alert.id,v)).toList());
        alertHistory.save(new FarmerAlertHistory(alert.id,"UNVERIFIED_WARNING_SENT",actor,report.village));
        List<FarmerAlertDelivery> deliveryRows=recipients.stream().map(s->new FarmerAlertDelivery(alert.id,s.id)).toList();
        deliveries.saveAll(deliveryRows);
        int[] result=dispatch(alert,recipients,deliveryRows,"NEW");
        return ResponseEntity.status(201).body(actionResult(alert,deliveryRows.size(),result[0],result[1]));
    }

    @PreAuthorize("hasAnyAuthority('OFFICER','ADMIN')")
    @PostMapping("/officer/alerts/{id}/correction")
    ResponseEntity<?> correctAlert(@PathVariable Long id,@Valid @RequestBody CorrectAlert input,Authentication auth) {
        Officer actor=coordinator(auth,true);if(actor==null)return ResponseEntity.status(403).body(Map.of("error","Only an active, designated alert coordinator can correct farmer alerts."));
        FarmerAlert alert=alerts.findById(id).orElse(null);if(alert==null)return ResponseEntity.notFound().build();
        if(alert.state!=FarmerAlertState.ACTIVE)return ResponseEntity.status(409).body(Map.of("error","This warning is already cancelled."));
        Village area=villages.findByNameIgnoreCaseAndActiveTrue(input.broadArea().trim()).orElse(null);
        if(area==null)return ResponseEntity.badRequest().body(Map.of("error","Choose an active broad-area village."));
        alert.broadArea=area.name;alert.eventVersion++;alert.updatedAt=Instant.now();alerts.save(alert);
        alertHistory.save(new FarmerAlertHistory(alert.id,"CORRECTED",actor,area.name));
        List<FarmerAlertDelivery> rows=deliveries.findByAlertId(alert.id);int[] result=dispatchExisting(alert,rows,"CORRECTED");
        return ResponseEntity.ok(actionResult(alert,rows.size(),result[0],result[1]));
    }

    @PreAuthorize("hasAnyAuthority('OFFICER','ADMIN')")
    @PostMapping("/officer/alerts/{id}/cancel")
    ResponseEntity<?> cancelAlert(@PathVariable Long id,Authentication auth) {
        Officer actor=coordinator(auth,true);if(actor==null)return ResponseEntity.status(403).body(Map.of("error","Only an active, designated alert coordinator can cancel farmer alerts."));
        FarmerAlert alert=alerts.findById(id).orElse(null);if(alert==null)return ResponseEntity.notFound().build();
        if(alert.state==FarmerAlertState.CANCELLED)return ResponseEntity.status(409).body(Map.of("error","This warning is already cancelled."));
        alert.state=FarmerAlertState.CANCELLED;alert.eventVersion++;alert.updatedAt=Instant.now();alerts.save(alert);
        alertHistory.save(new FarmerAlertHistory(alert.id,"CANCELLED",actor,alert.broadArea));
        List<FarmerAlertDelivery> rows=deliveries.findByAlertId(alert.id);int[] result=dispatchExisting(alert,rows,"CANCELLED");
        return ResponseEntity.ok(actionResult(alert,rows.size(),result[0],result[1]));
    }

    @PreAuthorize("hasAnyAuthority('OFFICER','ADMIN')")
    @GetMapping("/officer/alerts")
    List<Map<String,Object>> listAlerts(Authentication auth) {
        if(coordinator(auth,false)==null)throw new org.springframework.security.access.AccessDeniedException("Coordinator role required.");
        return alerts.findAllByOrderByCreatedAtDesc().stream().map(this::alertDto).toList();
    }

    Officer coordinator(Authentication auth,boolean mustCoordinate) {
        if(auth==null)return null;
        Officer officer=officers.findByUsername(auth.getName()).orElse(null);
        if(officer==null||!officer.active||(mustCoordinate&&!officer.alertCoordinator))return null;
        return officer;
    }

    int[] dispatch(FarmerAlert alert,List<FarmerAlertSubscription> recipients,List<FarmerAlertDelivery> rows,String action) {
        Map<Long,String> tokens=new HashMap<>();for(FarmerAlertSubscription s:recipients)tokens.put(s.id,s.expoPushToken);
        List<ExpoTicket> tickets=push.send(rows,tokens,title(action),body(alert,action),alert.id,alert.eventVersion);
        int accepted=0,failed=0;Instant now=Instant.now();
        for(int i=0;i<rows.size();i++){
            FarmerAlertDelivery row=rows.get(i);ExpoTicket ticket=i<tickets.size()?tickets.get(i):new ExpoTicket("FAILED",null);
            row.attempts++;row.lastAttemptAt=now;row.lastPushStatus=ticket.status();row.expoTicketId=ticket.ticketId();
            if("EXPO_ACCEPTED".equals(ticket.status()))accepted++;else failed++;
        }
        deliveries.saveAll(rows);return new int[]{accepted,failed};
    }

    int[] dispatchExisting(FarmerAlert alert,List<FarmerAlertDelivery> rows,String action) {
        List<FarmerAlertSubscription> active=new ArrayList<>();List<FarmerAlertDelivery> activeRows=new ArrayList<>();
        for(FarmerAlertDelivery row:rows){FarmerAlertSubscription sub=subscriptions.findById(row.subscriptionId).orElse(null);if(sub!=null&&sub.active&&sub.expoPushToken!=null){active.add(sub);activeRows.add(row);}}
        return dispatch(alert,active,activeRows,action);
    }

    String title(String action){return demoMode?"DEMO field safety alert":"Field safety alert";}
    String body(FarmerAlert alert,String action){
        String demo=demoMode?"DEMO: no help will be sent. / डेमो: सहायता नहीं भेजी जाएगी। ":"";
        return switch(action){
            case "NEW" -> demo+"UNVERIFIED report near "+alert.broadArea+". Stay away; do not approach. Call 112 in an emergency. / "+alert.broadArea+" के पास आग की अप्रमाणित सूचना। दूर रहें, पास न जाएँ। आपातकाल में 112 पर कॉल करें।";
            case "CORRECTED" -> demo+"UPDATE: broad area is "+alert.broadArea+". Stay away; do not approach. Call 112 in an emergency. / अपडेट: व्यापक क्षेत्र "+alert.broadArea+" है। दूर रहें, पास न जाएँ। आपातकाल में 112 पर कॉल करें।";
            default -> demo+"CANCELLED: the earlier warning was cancelled by a coordinator. Stay away from danger and call 112 in an emergency. / रद्द: पहले की चेतावनी समन्वयक ने रद्द की है। खतरे से दूर रहें; आपातकाल में 112 पर कॉल करें।";
        };
    }

    AlertActionResult actionResult(FarmerAlert alert,int recipients,int accepted,int failed){
        return new AlertActionResult(alert.id,alert.state.name(),recipients,accepted,failed,demoMode,
            failed>0?"Push was not confirmed for every opted-in device. Expo acceptance is not proof of device delivery. Call 112 in an emergency.":"Expo accepted the push request; this does not confirm delivery to devices. Call 112 in an emergency.");
    }

    Map<String,Object> alertDto(FarmerAlert alert){
        List<String> targetVillages=targets.findByAlertIdOrderByVillageAsc(alert.id).stream().map(t->t.village).toList();
        List<FarmerAlertDelivery> deliveryRows=deliveries.findByAlertId(alert.id);
        int accepted=(int)deliveryRows.stream().filter(d->"EXPO_ACCEPTED".equals(d.lastPushStatus)).count();
        int failed=(int)deliveryRows.stream().filter(d->"FAILED".equals(d.lastPushStatus)).count();
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("id",alert.id);out.put("reportReference",alert.reportReference);out.put("state",alert.state.name());out.put("broadArea",alert.broadArea);
        out.put("targetVillages",targetVillages);out.put("createdBy",alert.createdBy);out.put("createdAt",alert.createdAt);out.put("updatedAt",alert.updatedAt);
        out.put("eventVersion",alert.eventVersion);out.put("recipients",deliveryRows.size());out.put("expoAccepted",accepted);out.put("failed",failed);
        out.put("history",alertHistory.findByAlertIdOrderByCreatedAtAsc(alert.id).stream().map(h->Map.of("action",h.action,"coordinatorName",h.coordinatorName,"coordinatorUsername",h.coordinatorUsername,"broadArea",Objects.toString(h.broadArea,""),"createdAt",h.createdAt)).toList());
        return out;
    }
}
