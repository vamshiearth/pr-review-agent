package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface UserSessionRepository extends JpaRepository<UserSession, String> {
  @Transactional @Modifying @Query("delete from UserSession s where s.user = :user")
  void deleteByUser(@Param("user") AppUser user);

  @Transactional @Modifying @Query("delete from UserSession s where s.expiresAt < :now")
  int deleteExpired(@Param("now") Instant now);
}
