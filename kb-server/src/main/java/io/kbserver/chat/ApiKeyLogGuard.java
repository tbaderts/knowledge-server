package io.kbserver.chat;

import org.slf4j.LoggerFactory;
import org.slf4j.Marker;
import org.springframework.beans.factory.DisposableBean;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;

/**
 * Keeps the chat provider's API key out of the log: any log event whose message, argument or
 * exception chain contains it is dropped, whichever library writes it (the provider SDK and Spring
 * AI log a failed answer with the provider's response). {@link KnowledgeChatService} logs every chat
 * failure itself, with the key redacted, so the failure stays visible.
 */
public final class ApiKeyLogGuard implements DisposableBean {

    private final Filter filter;
    private final LoggerContext context;

    public ApiKeyLogGuard(String key) {
        String secret = key == null ? "" : key.strip();
        this.context = !secret.isEmpty() && LoggerFactory.getILoggerFactory() instanceof LoggerContext c ? c : null;
        this.filter = context == null ? null : new Filter(secret);
        if (context != null) {
            filter.start();
            context.addTurboFilter(filter);
        }
    }

    boolean active() {
        return context != null;
    }

    @Override
    public void destroy() {
        if (context != null) {
            context.getTurboFilterList().remove(filter);
        }
    }

    static final class Filter extends TurboFilter {

        private final String secret;

        Filter(String secret) {
            this.secret = secret;
        }

        @Override
        public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
            if (contains(format) || containsIn(t)) {
                return FilterReply.DENY;
            }
            if (params != null) {
                for (Object param : params) {
                    // any argument: Logback formats it with toString(), e.g. a map of request headers
                    if ((param instanceof Throwable thrown && containsIn(thrown)) || contains(String.valueOf(param))) {
                        return FilterReply.DENY;
                    }
                }
            }
            return FilterReply.NEUTRAL;
        }

        private boolean contains(String text) {
            return text != null && text.contains(secret);
        }

        private boolean containsIn(Throwable t) {
            for (int depth = 0; t != null && depth < 16; t = t.getCause(), depth++) {
                if (contains(t.getMessage()) || contains(t.toString())) {
                    return true;
                }
                for (Throwable suppressed : t.getSuppressed()) {
                    if (contains(suppressed.getMessage())) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
