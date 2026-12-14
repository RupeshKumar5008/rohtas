package in.rohtas.fire;
import jakarta.persistence.*; import java.time.Instant;
enum Role { OFFICER, ADMIN }
enum ReportStatus { SENT, ACKNOWLEDGED, TEAM_SENT, CLOSED, FALSE_DUPLICATE }
@Entity @Table(name="officers") class Officer {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id; @Column(unique=true,nullable=false) String username; @Column(nullable=false) String passwordHash; @Enumerated(EnumType.STRING) Role role; String displayName; String phone; boolean active=true; boolean backup=false;
 protected Officer(){} Officer(String u,String p,Role r,String n,boolean b){username=u;passwordHash=p;role=r;displayName=n;backup=b;}
}
@Entity @Table(name="villages") class Village { @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id; @Column(nullable=false,unique=true) String name; String block="Kargahar"; boolean active=true; protected Village(){} Village(String n){name=n;} }
@Entity @Table(name="fire_reports") class FireReport {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id; @Column(nullable=false,unique=true) String reference; @Column(nullable=false) String residentToken; @Column(nullable=false) String phone; boolean phoneVerified=false; @Column(nullable=false) String village; String landmark; String description; Double latitude; Double longitude; @Lob byte[] photoData; String photoContentType; @Enumerated(EnumType.STRING) ReportStatus status=ReportStatus.SENT; Instant createdAt=Instant.now(); Instant updatedAt=Instant.now(); boolean backupAlerted=false;
 protected FireReport(){}
}
@Entity @Table(name="report_history") class ReportHistory { @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id; Long reportId; String status; String note; String actor; Instant createdAt=Instant.now(); protected ReportHistory(){} ReportHistory(Long i,String s,String n,String a){reportId=i;status=s;note=n;actor=a;} }
