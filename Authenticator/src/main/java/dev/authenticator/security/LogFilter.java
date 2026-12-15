package dev.authenticator.security;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;
import org.apache.logging.log4j.message.ParameterizedMessage;

import java.util.Locale;

public final class LogFilter extends AbstractFilter {

    private static final String ISSUED_MARKER = "issued server command:";

    private final SessionManager sessionManager;

    public LogFilter(SessionManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    public void install() {
        Logger root = (Logger) LogManager.getRootLogger();
        root.addFilter(this);
        start();
    }

    public void uninstall() {
        stop();
    }

    private Result evaluate(String message) {
        if (message == null || message.isEmpty()) {
            return Result.NEUTRAL;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        int markerIdx = lower.indexOf(ISSUED_MARKER);
        if (markerIdx < 0) {
            return Result.NEUTRAL;
        }

        if (lower.contains("/auth change-password")
                || lower.contains("/auth change-user-password")
                || lower.contains("/authenticator:auth change-password")
                || lower.contains("/authenticator:auth change-user-password")) {
            return Result.DENY;
        }

        String beforeMarker = lower.substring(0, markerIdx).trim();
        int lastSpace = beforeMarker.lastIndexOf(' ');
        String issuer = lastSpace >= 0 ? beforeMarker.substring(lastSpace + 1) : beforeMarker;
        if (sessionManager.getUnauthUsernamesLower().contains(issuer)) {
            return Result.DENY;
        }

        return Result.NEUTRAL;
    }

    @Override
    public Result filter(LogEvent event) {
        if (event == null || event.getMessage() == null) {
            return Result.NEUTRAL;
        }
        return evaluate(event.getMessage().getFormattedMessage());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        return msg == null ? Result.NEUTRAL : evaluate(msg.getFormattedMessage());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
        return msg == null ? Result.NEUTRAL : evaluate(msg.toString());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
        if (msg == null) {
            return Result.NEUTRAL;
        }
        String formatted = (params != null && params.length > 0)
                ? ParameterizedMessage.format(msg, params)
                : msg;
        return evaluate(formatted);
    }
}
