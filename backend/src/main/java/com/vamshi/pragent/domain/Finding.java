
package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="findings")
public class Finding {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch=FetchType.LAZY) public ReviewJob reviewJob;
  @Column(nullable=false) public String filePath; public Integer line;
  @Enumerated(EnumType.STRING) @Column(nullable=false) public Enums.Severity severity;
  @Enumerated(EnumType.STRING) @Column(nullable=false) public Enums.Category category;
  @Column(nullable=false, length=4000) public String message; @Column(length=4000) public String suggestedFix;
  @Column(length=2000) public String patternReference; public Instant createdAt;
  @PrePersist void pre(){ createdAt=Instant.now(); }
}
