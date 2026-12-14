package in.rohtas.fire;
import org.springframework.data.jpa.repository.JpaRepository; import java.util.*;
interface OfficerRepo extends JpaRepository<Officer,Long>{ Optional<Officer> findByUsername(String username); List<Officer> findByBackupTrueAndActiveTrue(); }
interface VillageRepo extends JpaRepository<Village,Long>{ Optional<Village> findByNameIgnoreCaseAndActiveTrue(String name); List<Village> findByActiveTrue(); }
interface ReportRepo extends JpaRepository<FireReport,Long>{ Optional<FireReport> findByReferenceAndResidentToken(String ref,String token); List<FireReport> findAllByOrderByCreatedAtDesc(); List<FireReport> findByStatusAndCreatedAtBeforeAndBackupAlertedFalse(ReportStatus status,java.time.Instant before); }
interface HistoryRepo extends JpaRepository<ReportHistory,Long>{ List<ReportHistory> findByReportIdOrderByCreatedAtAsc(Long id); }
