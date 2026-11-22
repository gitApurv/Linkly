package com.linkly.streams;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;

import java.time.Duration;

@Configuration
@EnableKafkaStreams
public class KafkaStreamsTopologyConfig {

    public static final String INPUT_TOPIC = "linkly.clicks.raw";

    private final LiveMetricsSink liveMetricsSink;

    public KafkaStreamsTopologyConfig(LiveMetricsSink liveMetricsSink) {
        this.liveMetricsSink = liveMetricsSink;
    }

    @Bean
    public KStream<String, String> kStream(StreamsBuilder builder) {
        KStream<String, String> stream = builder.stream(INPUT_TOPIC, Consumed.with(Serdes.String(), Serdes.String()));

        // Group by shortCode key and compute 1-minute tumbling windows
        stream.groupByKey()
                .windowedBy(TimeWindows.ofSizeWithNoGrace(Duration.ofMinutes(1)))
                .count(Materialized.as("linkly-clicks-1m-store"))
                .toStream()
                .foreach((windowedKey, count) -> {
                    String shortCode = windowedKey.key();
                    if (count != null && shortCode != null) {
                        liveMetricsSink.recordLiveClick(shortCode, count);
                    }
                });

        return stream;
    }
}
