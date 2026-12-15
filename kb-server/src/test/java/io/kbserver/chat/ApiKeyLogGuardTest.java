package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** A log line carrying the key is dropped, wherever the key is; other lines are kept. */
class ApiKeyLogGuardTest {

    private final Logger log = (Logger) LoggerFactory.getLogger("some.provider.Sdk");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void capture() {
        appender.start();
        log.addAppender(appender);
        log.setLevel(Level.DEBUG);
    }

    @AfterEach
    void release() {
        log.detachAppender(appender);
        log.setLevel(null);
    }

    private List<String> lines() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void dropsLinesWithTheKeyAndKeepsTheRest() {
        ApiKeyLogGuard guard = new ApiKeyLogGuard("sk-guard-1");
        try {
            assertThat(guard.active()).isTrue();
            log.error("request failed with key sk-guard-1");
            log.debug("request failed: {}", "header sk-guard-1");
            log.error("request failed", new IllegalStateException("wrapped", new RuntimeException("401 sk-guard-1")));
            log.warn("request headers {}", java.util.Map.of("x-api-key", "sk-guard-1"));
            log.error("visible line");
        } finally {
            guard.destroy();
        }
        log.error("after sk-guard-1");    // the guard is gone with its context
        assertThat(lines()).containsExactly("visible line", "after sk-guard-1");
    }

    @Test
    void withoutAKeyNothingIsFiltered() {
        assertThat(new ApiKeyLogGuard("  ").active()).isFalse();
    }
}
