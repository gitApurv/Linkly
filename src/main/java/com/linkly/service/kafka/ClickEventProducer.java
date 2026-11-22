package com.linkly.service.kafka;

import com.linkly.dto.LinkClickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
public class ClickEventProducer {

    private static final Logger log = LoggerFactory.getLogger(ClickEventProducer.class);
    public static final String TOPIC = "linkly.clicks.raw";

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public ClickEventProducer(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    /**
     * Publishes click telemetry event asynchronously to Kafka in virtual thread (<1 ms).
     */
    public void publishClickEvent(LinkClickEvent event) {
        try {
            kafkaTemplate.send(TOPIC, event.shortCode(), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("Failed to deliver click event for slug: {}", event.shortCode(), ex);
                        }
                    });
        } catch (Exception e) {
            log.error("Error submitting click event to Kafka for slug: {}", event.shortCode(), e);
        }
    }
}
