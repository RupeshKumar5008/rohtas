package in.rohtas.fire;
import org.springframework.data.jpa.repository.JpaRepository; import java.util.*;
interface OfficerRepo extends JpaRepository<Officer,Long>{ Optional<Officer> findByUsername(String username); List<Officer> findByBackupTrueAndActiveTrue(); List<Officer> findByBackupTrueAndAlertCoordinatorTrueAndActiveTrue(); }
interface VillageRepo extends JpaRepository<Village,Long>{ Optional<Village> findByNameIgnoreCaseAndActiveTrue(String name); List<Village> findByActiveTrue(); }
interface ReportRepo extends JpaRepository<FireReport,Long>{ Optional<FireReport> findByReferenceAndResidentToken(String ref,String token); Optional<FireReport> findByIdempotencyKeyHash(String hash); List<FireReport> findAllByOrderByCreatedAtDesc(); List<FireReport> findByStatusAndCreatedAtBeforeAndBackupAlertedFalse(ReportStatus status,java.time.Instant before); }
interface HistoryRepo extends JpaRepository<ReportHistory,Long>{ List<ReportHistory> findByReportIdOrderByCreatedAtAsc(Long id); }
interface ReportVerificationHistoryRepo extends JpaRepository<ReportVerificationHistory,Long>{ List<ReportVerificationHistory> findByReportIdOrderByCreatedAtAsc(Long reportId); }
interface SmokeObservationRepo extends JpaRepository<SmokeObservation,Long>{ List<SmokeObservation> findByReportIdOrderByCreatedAtAsc(Long reportId); long countByReportId(Long reportId); boolean existsByReportIdAndResidentTokenHash(Long reportId,String hash); }
interface FarmerAlertSubscriptionRepo extends JpaRepository<FarmerAlertSubscription,Long>{ Optional<FarmerAlertSubscription> findByExpoPushToken(String token); List<FarmerAlertSubscription> findByVillageInAndActiveTrue(Collection<String> villages); List<FarmerAlertSubscription> findByVillageAndActiveTrue(String village); }
interface FarmerAlertRepo extends JpaRepository<FarmerAlert,Long>{ Optional<FarmerAlert> findByReportReference(String reportReference); List<FarmerAlert> findAllByOrderByCreatedAtDesc(); }
interface FarmerAlertTargetRepo extends JpaRepository<FarmerAlertTarget,Long>{ List<FarmerAlertTarget> findByAlertIdOrderByVillageAsc(Long alertId); }
interface FarmerAlertDeliveryRepo extends JpaRepository<FarmerAlertDelivery,Long>{ List<FarmerAlertDelivery> findByAlertId(Long alertId); void deleteBySubscriptionId(Long subscriptionId); }
interface FarmerAlertHistoryRepo extends JpaRepository<FarmerAlertHistory,Long>{ List<FarmerAlertHistory> findByAlertIdOrderByCreatedAtAsc(Long alertId); }
