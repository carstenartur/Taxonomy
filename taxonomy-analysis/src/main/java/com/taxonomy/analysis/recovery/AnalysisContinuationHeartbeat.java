package com.taxonomy.analysis.recovery;

import com.taxonomy.analysis.recovery.AnalysisContinuationStore.Claim;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** One application timer watches local executions independently of provider request latency. */
@Component
class AnalysisContinuationHeartbeat implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(AnalysisContinuationHeartbeat.class);
    private final ConcurrentMap<String, Claim> watched = new ConcurrentHashMap<>();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService renewals = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService timer;
    private final Predicate<Claim> renew;

    @Autowired
    AnalysisContinuationHeartbeat(AnalysisContinuationStore store) {
        this(store::renewLocal, Duration.ofSeconds(25));
    }

    AnalysisContinuationHeartbeat(Predicate<Claim> renew, Duration interval) {
        this.renew = renew;
        timer = Executors.newSingleThreadScheduledExecutor(task -> {
            var thread = new Thread(task, "analysis-continuation-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        long millis = interval.toMillis();
        timer.scheduleWithFixedDelay(() -> watched.forEach(this::scheduleRenewal), millis, millis, TimeUnit.MILLISECONDS);
    }

    private void scheduleRenewal(String token, Claim claim) {
        // A row lock or slow connection may delay this token. Other tokens still get their own renewal.
        if (!inFlight.add(token)) return;
        try {
            renewals.execute(() -> renewIfWatched(token, claim));
        } catch (RejectedExecutionException shuttingDown) {
            inFlight.remove(token);
        }
    }

    private void renewIfWatched(String token, Claim claim) {
        try {
            if (watched.get(token) == claim && !renew.test(claim)) watched.remove(token, claim);
        } catch (RuntimeException failure) {
            // A temporary database failure is not proof of lease loss. The database validates it on every write.
            if (watched.get(token) == claim)
                LOGGER.warn("Could not renew analysis journal {} ({})", claim.id(), failure.getClass().getSimpleName());
        } finally {
            inFlight.remove(token);
        }
    }

    void watch(Claim claim) {
        if (!timer.isShutdown()) watched.put(claim.token(), claim);
    }

    void unwatch(Claim claim) { watched.remove(claim.token(), claim); }

    @Override
    @PreDestroy
    public void close() {
        timer.shutdownNow();
        watched.clear();
        renewals.shutdownNow();
    }
}
