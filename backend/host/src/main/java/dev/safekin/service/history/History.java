package dev.safekin.service.history;

import dev.safekin.service.Failure;
import dev.safekin.service.access.Decision;
import dev.safekin.service.access.Expiry;
import dev.safekin.service.history.Encrypted.*;
import java.time.Clock;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class History {
    private final ScopedReads reads;
    private final RecordStore records;
    private final Authenticity verify;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    History(
            ScopedReads reads,
            RecordStore records,
            Authenticity verify,
            ApplicationEventPublisher events,
            Clock clock) {
        this.reads = reads;
        this.records = records;
        this.verify = verify;
        this.events = events;
        this.clock = clock;
    }

    public void checkEntries(Decision d, List<Entry> entries) {
        d.require(Decision.Use.PUBLISH);
        Set<String> days = new HashSet<>();
        Set<UUID> ids = new HashSet<>();
        for (var entry : entries) {
            if (!days.add(entry.metric() + "/" + entry.kind() + "/" + entry.day())
                    || !ids.add(entry.recordId())) throw Failure.invalid();
            verify.entry(d, entry);
        }
    }

    public void checkEnvelopes(Decision d, List<Envelope> envelopes) {
        d.require(Decision.Use.WRAP);
        Set<UUID> ids = new HashSet<>();
        for (var e : envelopes) {
            if (!ids.add(e.recordId())) throw Failure.invalid();
            verify.envelope(d, e, records.eligible(d, e));
        }
    }

    public List<Result> publish(Decision d, List<Entry> entries) {
        checkEntries(d, entries);
        var now = clock.instant();
        var result = entries.stream().map(e -> records.save(d, e, now)).toList();
        d.require(Decision.Use.PUBLISH);
        if (result.contains(Result.applied)) events.publishEvent(new Changed(d.owner()));
        return result;
    }

    public List<Result> deliver(Decision d, List<Envelope> envelopes) {
        checkEnvelopes(d, envelopes);
        var now = clock.instant();
        var result = envelopes.stream().map(e -> records.deliver(d, e, now)).toList();
        d.require(Decision.Use.WRAP);
        if (result.contains(Result.applied)) events.publishEvent(new Changed(d.owner()));
        return result;
    }

    public int expire(Expiry expiry) {
        int count = records.expire(expiry);
        if (count > 0 || expiry.retired() > 0) events.publishEvent(new Changed(expiry.owner()));
        return count;
    }

    public void trim(Decision d) {
        records.trim(d);
        events.publishEvent(new Changed(d.owner()));
    }

    public void erase(Decision d) {
        records.erase(d);
        events.publishEvent(new Changed(d.owner()));
    }

    public void removeWraps(Decision d) {
        records.revoke(d);
        events.publishEvent(new Changed(d.owner()));
    }

    public Page page(Decision d, String cursor, int limit) {
        return reads.page(d, cursor, limit);
    }

    public SharedRecord record(Decision d, UUID record) {
        return reads.record(d, record);
    }

    public Freshness freshness(Decision d) {
        d.require(Decision.Use.FRESHNESS);
        return reads.summary(d);
    }

    public String streamMarker(Decision d) {
        d.require(Decision.Use.STREAM);
        return reads.summary(d).marker();
    }
}
