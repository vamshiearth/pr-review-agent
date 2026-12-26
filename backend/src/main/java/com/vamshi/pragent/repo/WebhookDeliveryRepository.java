package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.WebhookDelivery;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, String> {
  @Transactional @Modifying @Query("delete from WebhookDelivery d where d.receivedAt < :before")
  int deleteOlderThan(@Param("before") Instant before);
}
