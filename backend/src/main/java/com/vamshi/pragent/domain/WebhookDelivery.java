
package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="webhook_deliveries")
public class WebhookDelivery {
  @Id public String deliveryId; @Column(nullable=false) public String event; public Instant receivedAt=Instant.now();
}
