package com.careflow;

import com.careflow.ai.AiService;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class RecoveryService {
    private final JdbcTemplate jdbc;
    private final AiService ai;

    RecoveryService(JdbcTemplate jdbc, AiService ai) {
        this.jdbc = jdbc;
        this.ai = ai;
    }

    @Transactional
    public void cancel(String agency, UUID shiftId) {
        lockAgency(agency);
        var shift = row("SELECT * FROM shift WHERE agency_id=? AND id=?", agency, shiftId);
        if (!jdbc.queryForList("SELECT id FROM recovery_case WHERE agency_id=? AND shift_id=?", agency, shiftId).isEmpty()) return;
        require("SCHEDULED".equals(shift.get("status")), "This shift cannot be cancelled");
        OffsetDateTime start = time(shift, "start_at");
        require(start.isAfter(OffsetDateTime.now()), "This shift has already started");
        UUID caseId = UUID.randomUUID();
        jdbc.update("UPDATE shift SET status='CANCELLED', version=version+1 WHERE agency_id=? AND id=?", agency, shiftId);
        jdbc.update("""
                INSERT INTO recovery_case(id, agency_id, shift_id, status, deadline_at)
                VALUES (?,?,?,'OPEN',?)
                """, caseId, agency, shiftId, start.minusHours(1));
        audit(agency, caseId, "SHIFT_CANCELLED", "Scheduled caregiver cancelled the shift.", "Coordinator");
        audit(agency, caseId, "CASE_OPENED", "Recovery case opened.", "CareFlow");
        List<Candidate> candidates = match(agency, shift);
        for (Candidate candidate : candidates) {
            jdbc.update("INSERT INTO candidate_evaluation VALUES (?,?,?,?,?,?)", caseId, candidate.caregiverId(),
                    agency, candidate.eligible(), candidate.score(), String.join("\n", candidate.reasons()));
        }
        long eligible = candidates.stream().filter(Candidate::eligible).count();
        audit(agency, caseId, "MATCH_COMPLETED", eligible + " eligible caregivers found.", "Matching engine");
        if (eligible == 0 || !start.minusHours(1).isAfter(OffsetDateTime.now())) {
            escalate(agency, caseId, eligible == 0 ? "No eligible caregiver is available." : "The decision deadline has passed.");
        }
    }

    @Transactional
    public void outreach(String agency, UUID caseId, UUID requestId) {
        lockAgency(agency);
        var recovery = recovery(agency, caseId);
        if (count("SELECT count(*) FROM workflow_job WHERE agency_id=? AND case_id=? AND job_type='OUTREACH'", agency, caseId) > 0) return;
        require("OPEN".equals(recovery.get("status")) && beforeDeadline(recovery), "Case is closed for outreach");
        var shift = row("SELECT * FROM shift WHERE agency_id=? AND id=?", agency, recovery.get("shift_id"));
        for (Candidate candidate : match(agency, shift)) {
            if (candidate.eligible()) {
                jdbc.update("""
                        INSERT INTO outreach_offer(id,agency_id,case_id,caregiver_id,status)
                        VALUES (?,?,?,?,'QUEUED')
                        """, UUID.randomUUID(), agency, caseId, candidate.caregiverId());
            }
        }
        if (count("SELECT count(*) FROM outreach_offer WHERE agency_id=? AND case_id=?", agency, caseId) == 0) {
            escalate(agency, caseId, "No caregiver remains eligible for outreach.");
            return;
        }
        jdbc.update("""
                INSERT INTO workflow_job(id,agency_id,case_id,job_type,state,due_at,correlation_id)
                VALUES (?,?,?,'OUTREACH','QUEUED',now(),?)
                """, UUID.randomUUID(), agency, caseId, requestId);
        transition(agency, caseId, "OUTREACH");
        audit(agency, caseId, "OUTREACH_QUEUED", "Fictional offers queued for delivery.", "Coordinator");
    }

    @Transactional
    public void respond(String agency, UUID offerId, String text, String eventId) {
        respond(agency, offerId, text, eventId, null, "Messaging simulator");
    }

    @Transactional
    public void respondForCaregiver(String agency, UUID offerId, String text, String eventId, UUID caregiverId, String actor) {
        respond(agency, offerId, text, eventId, Objects.requireNonNull(caregiverId), actor);
    }

    private void respond(String agency, UUID offerId, String text, String eventId, UUID caregiverId, String actor) {
        lockAgency(agency);
        var offer = caregiverId == null
                ? row("SELECT * FROM outreach_offer WHERE agency_id=? AND id=?", agency, offerId)
                : row("SELECT * FROM outreach_offer WHERE agency_id=? AND id=? AND caregiver_id=?", agency, offerId, caregiverId);
        String key = offerId + ":" + eventId;
        if (count("SELECT count(*) FROM inbound_event WHERE agency_id=? AND idempotency_key=?", agency, key) > 0) return;
        UUID caseId = (UUID) offer.get("case_id");
        var recovery = recovery(agency, caseId);
        require(!isClosed(recovery) && beforeDeadline(recovery), "Case is closed for replies");
        require(List.of("DELIVERED", "NEEDS_REVIEW").contains(offer.get("status")), "Offer cannot accept another reply");
        var interpretation = ai.classifyReply(text);
        String status = interpretation.reviewRequired() ? "NEEDS_REVIEW" : switch (interpretation.intent()) {
            case ACCEPT -> "ACCEPTED";
            case DECLINE -> "DECLINED";
            case UNCERTAIN -> "NEEDS_REVIEW";
        };
        jdbc.update("INSERT INTO inbound_event(idempotency_key,agency_id,result) VALUES (?,?,?)", key, agency, status);
        jdbc.update("UPDATE outreach_offer SET status=?,reply_text=?,interpretation=? WHERE agency_id=? AND id=?",
                status, text, interpretation.rationale(), agency, offerId);
        audit(agency, caseId, "REPLY_RECORDED", "Simulated reply received for offer " + offerId + ".", actor);
        audit(agency, caseId, "REPLY_INTERPRETED", status + ". " + interpretation.rationale(), "Reply interpreter");
        updateFromOffers(agency, caseId);
    }

    @Transactional
    public void approve(String agency, UUID caseId, UUID caregiverId) {
        approve(agency, caseId, caregiverId, "Coordinator");
    }

    @Transactional
    public void approve(String agency, UUID caseId, UUID caregiverId, String actor) {
        lockAgency(agency);
        var recovery = recovery(agency, caseId);
        require("AWAITING_APPROVAL".equals(recovery.get("status")) && beforeDeadline(recovery), "Case is no longer awaiting approval");
        require(count("""
                SELECT count(*) FROM outreach_offer WHERE agency_id=? AND case_id=?
                  AND caregiver_id=? AND status='ACCEPTED'
                """, agency, caseId, caregiverId) == 1, "A confirmed caregiver reply is required");
        var shift = row("SELECT * FROM shift WHERE agency_id=? AND id=?", agency, recovery.get("shift_id"));
        require(match(agency, shift).stream().anyMatch(candidate ->
                candidate.caregiverId().equals(caregiverId) && candidate.eligible()), "Caregiver is no longer eligible");
        jdbc.update("UPDATE shift SET caregiver_id=?,status='ASSIGNED',version=version+1 WHERE agency_id=? AND id=?",
                caregiverId, agency, recovery.get("shift_id"));
        jdbc.update("UPDATE recovery_case SET approved_caregiver_id=? WHERE agency_id=? AND id=?", caregiverId, agency, caseId);
        transition(agency, caseId, "ASSIGNED");
        jdbc.update("""
                UPDATE outreach_offer SET status='CLOSED' WHERE agency_id=? AND case_id=?
                  AND caregiver_id<>? AND status IN ('QUEUED','DELIVERED','ACCEPTED','NEEDS_REVIEW')
                """, agency, caseId, caregiverId);
        audit(agency, caseId, "ASSIGNMENT_APPROVED", "Replacement approved for caregiver " + caregiverId + ".", actor);
    }

    @Transactional(timeoutString = "${careflow.worker.transaction-timeout-seconds:8}")
    public DeliveryOutcome deliver(String agency, UUID jobId, int expectedAttempts) {
        if (!lockJobAgency(agency)) return DeliveryOutcome.SKIPPED;
        var queue = jdbc.queryForList("""
                SELECT case_id FROM workflow_job
                WHERE agency_id=? AND id=? AND state='QUEUED' AND attempts=? AND due_at<=now()
                """, agency, jobId, expectedAttempts);
        if (queue.isEmpty()) return DeliveryOutcome.SKIPPED;
        UUID caseId = (UUID) queue.getFirst().get("case_id");
        var recovery = recovery(agency, caseId);
        DeliveryOutcome outcome = DeliveryOutcome.SKIPPED;
        if (!isClosed(recovery) && beforeDeadline(recovery)) {
            var offers = jdbc.queryForList("SELECT id FROM outreach_offer WHERE agency_id=? AND case_id=? AND status='QUEUED'", agency, caseId);
            for (var offer : offers) {
                int inserted = jdbc.update("INSERT INTO simulated_delivery(offer_id) VALUES (?) ON CONFLICT DO NOTHING", offer.get("id"));
                jdbc.update("UPDATE outreach_offer SET status='DELIVERED' WHERE agency_id=? AND id=?", agency, offer.get("id"));
                if (inserted == 1) {
                    audit(agency, caseId, "OFFER_DELIVERED", "Fictional offer delivered: " + offer.get("id"), "Messaging simulator");
                    outcome = DeliveryOutcome.DELIVERED;
                }
            }
        } else if (!isClosed(recovery)) {
            escalate(agency, caseId, "The decision deadline has passed.");
        }
        jdbc.update("UPDATE workflow_job SET state='DONE', attempts=attempts+1 WHERE agency_id=? AND id=?", agency, jobId);
        return outcome;
    }

    @Transactional(timeoutString = "${careflow.worker.transaction-timeout-seconds:8}")
    public DeliveryOutcome recordDeliveryFailure(String agency, UUID jobId, int expectedAttempts) {
        if (!lockJobAgency(agency)) return DeliveryOutcome.SKIPPED;
        int attempts = expectedAttempts + 1;
        boolean terminal = attempts >= 3;
        var jobs = jdbc.query("""
                UPDATE workflow_job SET attempts=?,state=?,due_at=now()+(? * interval '1 second')
                WHERE agency_id=? AND id=? AND state='QUEUED' AND attempts=? AND due_at<=now()
                RETURNING case_id
                """, (rs, n) -> rs.getObject(1, UUID.class), attempts, terminal ? "FAILED" : "QUEUED",
                terminal ? 0 : 1 << attempts, agency, jobId, expectedAttempts);
        if (jobs.isEmpty()) return DeliveryOutcome.SKIPPED;
        UUID caseId = jobs.getFirst();
        if (!isClosed(recovery(agency, caseId))) {
            audit(agency, caseId, terminal ? "DELIVERY_FAILED" : "DELIVERY_RETRY",
                    "Simulated delivery attempt " + attempts + " failed.", "Workflow worker");
            if (terminal) transition(agency, caseId, "NEEDS_REVIEW");
        }
        return terminal ? DeliveryOutcome.FAILED : DeliveryOutcome.RETRIED;
    }

    @Transactional(timeoutString = "${careflow.worker.transaction-timeout-seconds:8}")
    public void expire(String agency, UUID caseId) {
        if (!lockJobAgency(agency)) return;
        var recovery = recovery(agency, caseId);
        if (!isClosed(recovery) && !beforeDeadline(recovery)) escalate(agency, caseId, "The decision deadline has passed.");
    }

    @Transactional
    public void changeDeadline(String agency, UUID caseId, OffsetDateTime deadline) {
        lockAgency(agency);
        var recovery = recovery(agency, caseId);
        var shift = row("SELECT * FROM shift WHERE agency_id=? AND id=?", agency, recovery.get("shift_id"));
        require(!isClosed(recovery) && beforeDeadline(recovery) && deadline.isAfter(OffsetDateTime.now())
                && !deadline.isAfter(time(shift, "start_at")), "Choose a future deadline at or before shift start for an open case");
        jdbc.update("UPDATE recovery_case SET deadline_at=?,version=version+1 WHERE agency_id=? AND id=?", deadline, agency, caseId);
        audit(agency, caseId, "DEADLINE_CHANGED", "Decision deadline changed to " + deadline + ".", "Coordinator");
    }

    @Transactional
    public void coordinatorEscalate(String agency, UUID caseId) {
        lockAgency(agency);
        require(!isClosed(recovery(agency, caseId)), "Case is already closed");
        escalate(agency, caseId, "Coordinator escalated the uncovered shift.");
    }

    private void updateFromOffers(String agency, UUID caseId) {
        var states = jdbc.queryForList("SELECT status FROM outreach_offer WHERE agency_id=? AND case_id=?", String.class, agency, caseId);
        if (states.contains("ACCEPTED")) transition(agency, caseId, "AWAITING_APPROVAL");
        else if (states.contains("NEEDS_REVIEW")) transition(agency, caseId, "NEEDS_REVIEW");
        else if (states.contains("DELIVERED") || states.contains("QUEUED")) transition(agency, caseId, "OUTREACH");
        else escalate(agency, caseId, "All contacted caregivers declined.");
    }

    private void escalate(String agency, UUID caseId, String reason) {
        jdbc.update("""
                UPDATE outreach_offer SET status='NO_RESPONSE' WHERE agency_id=? AND case_id=?
                  AND status IN ('QUEUED','DELIVERED')
                """, agency, caseId);
        transition(agency, caseId, "ESCALATED");
        audit(agency, caseId, "CASE_ESCALATED", reason, "CareFlow");
    }

    private void transition(String agency, UUID caseId, String status) {
        jdbc.update("""
                UPDATE recovery_case SET status=?,version=version+1,
                    closed_at=CASE WHEN ? IN ('ASSIGNED','ESCALATED') THEN now() ELSE NULL END
                WHERE agency_id=? AND id=? AND status<>?
                """, status, status, agency, caseId, status);
    }

    private List<Candidate> match(String agency, Map<String, Object> shift) {
        return jdbc.query("""
                SELECT c.id,c.name,c.active,c.available,c.skills,
                    EXISTS (SELECT 1 FROM shift s WHERE s.agency_id=c.agency_id AND s.caregiver_id=c.id
                        AND s.status IN ('SCHEDULED','ASSIGNED') AND s.id<>?
                        AND s.start_at<? AND s.end_at>?) AS overlaps
                FROM caregiver c WHERE c.agency_id=?
                """, (rs, n) -> {
            UUID id = rs.getObject("id", UUID.class);
            List<String> reasons = new ArrayList<>();
            List<String> skills = List.of(rs.getString("skills").split("\\|"));
            if (!rs.getBoolean("active")) reasons.add("Inactive caregiver");
            if (!rs.getBoolean("available")) reasons.add("Unavailable");
            if (!skills.contains(shift.get("required_skill"))) reasons.add("Missing required skill");
            if (rs.getBoolean("overlaps")) reasons.add("Overlapping visit");
            if (id.equals(shift.get("caregiver_id"))) reasons.add("Original caregiver");
            boolean eligible = reasons.isEmpty();
            if (eligible) reasons.add("Available and qualified with " + skills.size() + " recorded skill(s)");
            return new Candidate(id, rs.getString("name"), eligible, eligible ? 80 + Math.min(20, skills.size()) : 0, reasons);
        }, shift.get("id"), shift.get("end_at"), shift.get("start_at"), agency).stream()
                .sorted(Comparator.comparingInt(Candidate::score).reversed()
                        .thenComparing(Candidate::name).thenComparing(Candidate::caregiverId)).toList();
    }

    void lockAgency(String agency) {
        row("SELECT id FROM agency WHERE id=? FOR UPDATE", agency);
    }

    private boolean lockJobAgency(String agency) {
        return !jdbc.queryForList("SELECT id FROM agency WHERE id=? FOR UPDATE", agency).isEmpty();
    }

    private Map<String, Object> recovery(String agency, UUID caseId) {
        return row("SELECT * FROM recovery_case WHERE agency_id=? AND id=?", agency, caseId);
    }

    private Map<String, Object> row(String sql, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found");
        return rows.getFirst();
    }

    private int count(String sql, Object... args) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, Integer.class, args));
    }

    private static boolean isClosed(Map<String, Object> recovery) {
        return List.of("ASSIGNED", "ESCALATED").contains(recovery.get("status"));
    }

    private static boolean beforeDeadline(Map<String, Object> recovery) {
        return time(recovery, "deadline_at").isAfter(OffsetDateTime.now());
    }

    static OffsetDateTime time(Map<String, Object> row, String field) {
        return ((java.sql.Timestamp) row.get(field)).toInstant().atOffset(java.time.ZoneOffset.UTC);
    }

    private void audit(String agency, UUID id, String type, String detail, String actor) {
        jdbc.update("INSERT INTO audit_event(agency_id,case_id,type,detail,actor,correlation_id) VALUES (?,?,?,?,?,?)",
                agency, id, type, detail, actor, id);
    }

    private static void require(boolean allowed, String detail) {
        if (!allowed) throw new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }

    record Candidate(UUID caregiverId, String name, boolean eligible, int score, List<String> reasons) {}
    enum DeliveryOutcome { SKIPPED, DELIVERED, RETRIED, FAILED }
}
