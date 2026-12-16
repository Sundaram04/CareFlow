package com.careflow;

import com.careflow.ai.AiService;
import com.careflow.ai.PolicyKnowledgeService;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class WorkspaceService {
    static final String VIEWER_AGENCY = "sample";
    private static final String TITLE = "Demo East operations policy";
    private static final String POLICY = """
            ## Escalation
            If no eligible caregiver has confirmed 60 minutes before the visit starts, escalate the uncovered shift to the on-call coordinator.

            ## Approval
            Only an agency coordinator may approve a replacement caregiver. Check qualifications, availability and schedule conflicts at approval. A caregiver reply is an offer response.

            ## Communication
            Use approved templates for caregiver outreach. Keep client medical history out of simulated offers.
            """;

    private final JdbcTemplate jdbc;
    private final PolicyKnowledgeService policies;
    private final AiService ai;
    private final RecoveryService recovery;
    private final AgencyMembers members;
    private final String zone;
    private final int maxActiveDemos;

    WorkspaceService(JdbcTemplate jdbc, PolicyKnowledgeService policies, AiService ai, RecoveryService recovery, AgencyMembers members,
                     @Value("${careflow.time-zone}") String zone,
                     @Value("${careflow.demo.max-active}") int maxActiveDemos) {
        this.jdbc = jdbc;
        this.policies = policies;
        this.ai = ai;
        this.recovery = recovery;
        this.members = members;
        this.zone = ZoneId.of(zone).getId();
        this.maxActiveDemos = maxActiveDemos;
    }

    @Transactional
    public AgencyMembers.Member startDemo() {
        // Serialize the capacity check across API instances sharing the database.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", 630105177L);
        int active = jdbc.queryForObject("SELECT count(*) FROM agency WHERE demo_expires_at > now()", Integer.class);
        if (active >= maxActiveDemos) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "The demo is at capacity. Try again later.");
        }
        String agency = "demo-" + UUID.randomUUID();
        seed(agency);
        jdbc.update("UPDATE agency SET demo_expires_at=now() + interval '4 hours' WHERE id=?", agency);
        return members.seedPersonas(agency);
    }

    @Transactional
    public void deleteExpiredDemos() {
        var expired = jdbc.queryForList("""
                SELECT id FROM agency WHERE id LIKE 'demo-%' AND demo_expires_at <= now()
                ORDER BY demo_expires_at LIMIT 10 FOR UPDATE SKIP LOCKED
                """, String.class);
        for (String agency : expired) {
            jdbc.update("DELETE FROM simulated_delivery WHERE offer_id IN (SELECT id FROM outreach_offer WHERE agency_id=?)", agency);
            jdbc.update("DELETE FROM inbound_event WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM audit_event WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM workflow_job WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM candidate_evaluation WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM outreach_offer WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM recovery_case WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM shift WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM agency_member WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM caregiver WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM policy_document WHERE agency_id=?", agency);
            jdbc.update("DELETE FROM agency WHERE id=?", agency);
        }
    }

    @Transactional
    public void seed(String agency) {
        if (jdbc.update("INSERT INTO agency(id,name) VALUES (?,?) ON CONFLICT DO NOTHING", agency, "Willow Creek Home Care") == 0) return;
        UUID original = caregiver(agency, "Maya Chen", "Mobility support|Companionship", true);
        caregiver(agency, "Jordan Lee", "Mobility support|Meal preparation|Companionship", true);
        caregiver(agency, "Sam Rivera", "Mobility support|Meal preparation", true);
        caregiver(agency, "Avery Brooks", "Mobility support", false);
        caregiver(agency, "Taylor Reed", "Meal preparation", true);
        caregiver(agency, "Nina Patel", "Companionship", true);
        OffsetDateTime start = OffsetDateTime.now().plusDays(1).withMinute(0).withSecond(0).withNano(0);
        shift(agency, "Eleanor Price", original, start, start.plusHours(4), "Mobility support");
        shift(agency, "Arthur Williams", original, start.plusHours(5), start.plusHours(7), "Companionship");
        shift(agency, "Rosa Martinez", null, start.plusDays(1), start.plusDays(1).plusHours(3), "Dementia care");
        UUID policy = policies.ingest(agency, TITLE, "1", POLICY);
        policies.approve(agency, policy);
    }

    @Transactional
    public void seedPublicPreview() {
        String agency = VIEWER_AGENCY;
        seed(agency);
        recovery.lockAgency(agency);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM recovery_case WHERE agency_id=?)
                """, Boolean.class, agency))) return;

        recovery.cancel(agency, sampleShift(agency, "Rosa Martinez"));
        UUID shiftId = sampleShift(agency, "Eleanor Price");
        recovery.cancel(agency, shiftId);
        UUID caseId = jdbc.queryForObject("SELECT id FROM recovery_case WHERE agency_id=? AND shift_id=?",
                UUID.class, agency, shiftId);
        recovery.outreach(agency, caseId, null);
        UUID jobId = jdbc.queryForObject(
                "SELECT id FROM workflow_job WHERE agency_id=? AND case_id=? AND job_type='OUTREACH'",
                UUID.class, agency, caseId);
        recovery.deliver(agency, jobId, 0);
        recovery.respond(agency, sampleOffer(agency, caseId, "Sam Rivera"),
                "Sorry, I can't take this shift.", "sample-decline");
        recovery.respond(agency, sampleOffer(agency, caseId, "Jordan Lee"),
                "Yes, I can cover this shift.", "sample-accept");
        UUID replacement = jdbc.queryForObject("SELECT id FROM caregiver WHERE agency_id=? AND name='Jordan Lee'",
                UUID.class, agency);
        recovery.approve(agency, caseId, replacement);
    }

    private UUID sampleShift(String agency, String client) {
        return jdbc.queryForObject("SELECT id FROM shift WHERE agency_id=? AND client_name=?", UUID.class, agency, client);
    }

    private UUID sampleOffer(String agency, UUID caseId, String caregiver) {
        return jdbc.queryForObject("""
                SELECT o.id FROM outreach_offer o
                JOIN caregiver c ON c.agency_id=o.agency_id AND c.id=o.caregiver_id
                WHERE o.agency_id=? AND o.case_id=? AND c.name=?
                """, UUID.class, agency, caseId, caregiver);
    }

    @Transactional
    public UUID caregiver(String agency, String name, String skills, boolean available) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO caregiver(id,agency_id,name,skills,available) VALUES (?,?,?,?,?)",
                id, agency, name, skills, available);
        return id;
    }

    @Transactional
    public void availability(String agency, UUID caregiver, boolean available) {
        jdbc.queryForObject("SELECT id FROM agency WHERE id=? FOR UPDATE", String.class, agency);
        if (jdbc.update("UPDATE caregiver SET available=? WHERE agency_id=? AND id=?", available, agency, caregiver) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caregiver not found");
        }
    }

    @Transactional
    public void shift(String agency, String client, UUID caregiver, OffsetDateTime start, OffsetDateTime end, String skill) {
        jdbc.queryForObject("SELECT id FROM agency WHERE id=? FOR UPDATE", String.class, agency);
        if (!end.isAfter(start)) throw new IllegalArgumentException("End must follow start");
        if (caregiver != null && jdbc.queryForList("SELECT id FROM caregiver WHERE agency_id=? AND id=?", agency, caregiver).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caregiver not found");
        }
        jdbc.update("""
                INSERT INTO shift(id,agency_id,client_name,caregiver_id,start_at,end_at,required_skill,status)
                VALUES (?,?,?,?,?,?,?,'SCHEDULED')
                """, UUID.randomUUID(), agency, client, caregiver, start, end, skill);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public State state(String agency, String token, boolean enabled) {
        Agency descriptor = jdbc.queryForObject("SELECT id,name FROM agency WHERE id=?",
                (rs, n) -> new Agency(rs.getString(1), rs.getString(2), zone), agency);
        var caregivers = jdbc.query("""
                SELECT id,name,skills,available AND active AS available FROM caregiver WHERE agency_id=? ORDER BY name,id
                """, (rs, n) -> new Caregiver(rs.getObject(1, UUID.class), rs.getString(2),
                List.of(rs.getString(3).split("\\|")), rs.getBoolean(4)), agency);
        var shifts = jdbc.query("""
                SELECT s.id,s.client_name,s.start_at,s.end_at,s.required_skill,s.status,c.name
                FROM shift s LEFT JOIN caregiver c ON c.agency_id=s.agency_id AND c.id=s.caregiver_id
                WHERE s.agency_id=? ORDER BY s.start_at,s.id
                """, (rs, n) -> new Shift(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class), rs.getObject(4, OffsetDateTime.class),
                rs.getString(5), rs.getString(6), rs.getString(7)), agency);
        var cases = jdbc.queryForList("SELECT * FROM recovery_case WHERE agency_id=? ORDER BY created_at DESC, (status='ASSIGNED') DESC, id", agency)
                .stream().map(row -> snapshot(agency, row)).toList();
        var library = jdbc.query("""
                SELECT id,title,version,status,content FROM policy_document
                WHERE agency_id=? AND (? OR status='APPROVED') ORDER BY title,version DESC
                """, (rs, n) -> new Policy(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getInt(3), rs.getString(4).replace("APPROVED", "ACTIVE"), rs.getString(5)), agency, !agency.equals(VIEWER_AGENCY));
        return new State(descriptor, token, !agency.equals(VIEWER_AGENCY), enabled, caregivers, shifts, cases, library,
                null, List.of(), List.of());
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public State caregiverState(AgencyMembers.Member user, String token, List<AgencyMembers.Member> personas) {
        String agency = user.agencyId();
        UUID caregiver = user.caregiverId();
        Agency descriptor = jdbc.queryForObject("SELECT id,name FROM agency WHERE id=?",
                (rs, n) -> new Agency(rs.getString(1), rs.getString(2), zone), agency);
        var shifts = jdbc.query("""
                SELECT s.id,s.client_name,s.start_at,s.end_at,s.required_skill,s.status,c.name
                FROM shift s JOIN caregiver c ON c.id=s.caregiver_id AND c.agency_id=s.agency_id
                WHERE s.agency_id=? AND s.caregiver_id=? AND s.status IN ('SCHEDULED','ASSIGNED') ORDER BY s.start_at,s.id
                """, (rs, n) -> new Shift(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class), rs.getObject(4, OffsetDateTime.class),
                rs.getString(5), rs.getString(6), rs.getString(7)), agency, caregiver);
        var inbox = jdbc.query("""
                SELECT o.id,s.client_name,s.start_at,s.end_at,s.required_skill,o.status,o.reply_text,
                    r.deadline_at,r.status AS case_status
                FROM outreach_offer o JOIN recovery_case r ON r.id=o.case_id AND r.agency_id=o.agency_id
                JOIN shift s ON s.id=r.shift_id AND s.agency_id=r.agency_id
                WHERE o.agency_id=? AND o.caregiver_id=? AND o.status<>'QUEUED' ORDER BY s.start_at,o.id
                """, (rs, n) -> new InboxOffer(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class), rs.getObject(4, OffsetDateTime.class), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getObject(8, OffsetDateTime.class), rs.getString(9)), agency, caregiver);
        return new State(descriptor, token, true, true, List.of(), shifts, List.of(), List.of(), user, personas, inbox);
    }

    private Case snapshot(String agency, Map<String, Object> row) {
        UUID id = (UUID) row.get("id");
        var candidates = jdbc.query("""
                SELECT e.caregiver_id,c.name,e.eligible,e.score,e.reasons FROM candidate_evaluation e
                JOIN caregiver c ON c.agency_id=e.agency_id AND c.id=e.caregiver_id
                WHERE e.agency_id=? AND e.case_id=? ORDER BY e.score DESC,c.name,c.id
                """, (rs, n) -> new RecoveryService.Candidate(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getBoolean(3), rs.getInt(4), List.of(rs.getString(5).split("\\n"))), agency, id);
        var offers = jdbc.query("""
                SELECT o.id,o.caregiver_id,c.name,o.status,o.reply_text,o.interpretation
                FROM outreach_offer o JOIN caregiver c ON c.agency_id=o.agency_id AND c.id=o.caregiver_id
                WHERE o.agency_id=? AND o.case_id=? ORDER BY c.name,c.id
                """, (rs, n) -> new Offer(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)), agency, id);
        var events = jdbc.query("""
                SELECT at,type,detail,actor,correlation_id FROM audit_event WHERE agency_id=? AND case_id=? ORDER BY id
                """, (rs, n) -> new Event(rs.getObject(1, OffsetDateTime.class), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getObject(5, UUID.class)), agency, id);
        String status = (String) row.get("status");
        long accepted = offers.stream().filter(offer -> offer.status().equals("ACCEPTED")).count();
        String question = status.equals("ESCALATED") ? "When should an uncovered shift be escalated?"
                : "Who can approve a replacement caregiver?";
        var citations = policies.retrieve(agency, question, 3);
        String facts = switch (status) {
            case "ASSIGNED" -> "A coordinator approved the replacement.";
            case "ESCALATED" -> "The case was escalated. See case activity for the reason.";
            default -> accepted + " simulated caregiver confirmation(s).";
        };
        String summary = facts + (citations.isEmpty() ? " No reliable approved agency policy found." : " Review the cited policy passages.");
        return new Case(id, (UUID) row.get("shift_id"), status, RecoveryService.time(row, "deadline_at"),
                (UUID) row.get("approved_caregiver_id"), candidates, offers, events, summary, citations);
    }

    AiService.Briefing briefing(String agency, UUID caseId) {
        var states = jdbc.queryForList("SELECT status FROM recovery_case WHERE agency_id=? AND id=?", String.class, agency, caseId);
        if (states.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found");
        String status = states.getFirst();
        String question = status.equals("ESCALATED") ? "When should an uncovered shift be escalated?"
                : "Who can approve a replacement caregiver?";
        return ai.brief(agency, "Recovery status: " + status + ". " + question);
    }

    record Agency(String id, String name, String timeZone) {}
    record Caregiver(UUID id, String name, List<String> skills, boolean available) {}
    record Shift(UUID id, String clientName, OffsetDateTime startAt, OffsetDateTime endAt,
                 String requiredSkill, String status, String caregiverName) {}
    record Offer(UUID id, UUID caregiverId, String caregiverName, String status, String replyText, String interpretation) {}
    record Event(OffsetDateTime at, String type, String detail, String actor, UUID correlationId) {}
    record Case(UUID id, UUID shiftId, String status, OffsetDateTime deadlineAt, UUID assignedCaregiverId,
                List<RecoveryService.Candidate> candidates, List<Offer> offers, List<Event> events,
                String briefing, List<AiService.Citation> citations) {}
    record Policy(UUID id, String title, int version, String status, String content) {}
    record InboxOffer(UUID id, String clientName, OffsetDateTime startAt, OffsetDateTime endAt, String requiredSkill,
                      String status, String replyText, OffsetDateTime deadlineAt, String caseStatus) {}
    record State(Agency agency, String csrfToken, boolean writable, boolean demoAvailable,
                 List<Caregiver> caregivers, List<Shift> shifts, List<Case> cases, List<Policy> policies,
                 AgencyMembers.Member principal, List<AgencyMembers.Member> demoPersonas, List<InboxOffer> inbox) {
        State withAccess(AgencyMembers.Member member, List<AgencyMembers.Member> personas) {
            List<Policy> visiblePolicies = member.role() == AgencyMembers.Role.ADMIN ? policies
                    : policies.stream().filter(policy -> policy.status().equals("ACTIVE")).toList();
            return new State(agency, csrfToken, writable, demoAvailable, caregivers, shifts, cases, visiblePolicies,
                    member, personas, inbox);
        }
    }
}
