package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="review_jobs")
public class ReviewJob{
@Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
@ManyToOne(fetch=FetchType.EAGER) public PullRequestRecord pullRequest;
public String headSha; @Enumerated(EnumType.STRING) @Column(nullable=false) public Enums.JobStatus status=Enums.JobStatus.QUEUED;
@Enumerated(EnumType.STRING) @Column(nullable=false) public Enums.ScoringMode scoringMode=Enums.ScoringMode.RULES;
@org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
public ReviewTrace trace;
@Column(nullable=false) public int attempts;
public Integer riskScore; public String errorMessage; public Long githubReviewId;
public Instant startedAt, finishedAt, createdAt, updatedAt;
@PrePersist void pre(){createdAt=updatedAt=Instant.now();} @PreUpdate void upd(){updatedAt=Instant.now();}
}
