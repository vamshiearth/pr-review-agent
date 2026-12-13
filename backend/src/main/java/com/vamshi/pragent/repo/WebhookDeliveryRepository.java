package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.WebhookDelivery; import org.springframework.data.jpa.repository.JpaRepository;
public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery,String>{}
