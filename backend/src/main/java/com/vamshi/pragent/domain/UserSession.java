package com.vamshi.pragent.domain;

import jakarta.persistence.*;

import java.time.Instant;

/** One browser that is signed in. Only a hash of its token is kept. */
@Entity
@Table(name = "user_sessions")
public class UserSession {
  @Id public String tokenHash;
  @ManyToOne(fetch = FetchType.EAGER, optional = false) public AppUser user;
  @Column(nullable = false) public Instant createdAt = Instant.now();
  @Column(nullable = false) public Instant expiresAt;
}
