package com.careconnect.patient_service.provisioning;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.careconnect.patient_service.exception.TooManyRequestsException;

@Component
public class RegistrationRateLimiter {

    private static final int SWEEP_ABOVE = 10_000;

    private final int maxPerCaller;
    private final int maxTotal;
    private final long windowMillis;

    private final Map<String, Deque<Long>> perCaller = new ConcurrentHashMap<>();
    private final Deque<Long> total = new ArrayDeque<>();

    public RegistrationRateLimiter(
            @Value("${app.registration.max-per-caller:5}") int maxPerCaller,
            @Value("${app.registration.max-total:60}") int maxTotal,
            @Value("${app.registration.window:PT1H}") Duration window) {
        this.maxPerCaller = maxPerCaller;
        this.maxTotal = maxTotal;
        this.windowMillis = window.toMillis();
    }

    public void check(String caller) {
        long now = System.currentTimeMillis();
        long cutoff = now - windowMillis;
        sweepIfLarge(cutoff);

        Deque<Long> hits = perCaller.computeIfAbsent(caller, key -> new ArrayDeque<>());
        boolean callerAllowed;
        synchronized (hits) {
            prune(hits, cutoff);
            hits.addLast(now);
            callerAllowed = hits.size() <= maxPerCaller;
        }

        synchronized (total) {
            prune(total, cutoff);
            total.addLast(now);
            if (!callerAllowed || total.size() > maxTotal) {
                throw new TooManyRequestsException(
                        "Too many clinic registrations. Try again later.");
            }
        }
    }

    private void sweepIfLarge(long cutoff) {
        if (perCaller.size() <= SWEEP_ABOVE) {
            return;
        }
        perCaller.values().removeIf(hits -> {
            synchronized (hits) {
                prune(hits, cutoff);
                return hits.isEmpty();
            }
        });
    }

    private static void prune(Deque<Long> hits, long cutoff) {
        while (!hits.isEmpty() && hits.peekFirst() <= cutoff) {
            hits.removeFirst();
        }
    }
}
