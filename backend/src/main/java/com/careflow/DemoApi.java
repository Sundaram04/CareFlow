package com.careflow;

import com.careflow.ai.AiService;
import com.careflow.ai.PolicyKnowledgeService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class DemoApi {
    private static final String AGENCY = "careflow.agency";
    private final WorkspaceService workspaces;
    private final RecoveryService recovery;
    private final PolicyKnowledgeService knowledge;
    private final boolean demoEnabled;

    DemoApi(WorkspaceService workspaces, RecoveryService recovery, PolicyKnowledgeService knowledge,
            @Value("${careflow.demo.enabled}") boolean demoEnabled) {
        this.workspaces = workspaces;
        this.recovery = recovery;
        this.knowledge = knowledge;
        this.demoEnabled = demoEnabled;
    }

    @GetMapping("/demo/state")
    WorkspaceService.State readState(HttpServletRequest request, CsrfToken csrf) {
        if (!demoEnabled) return workspaces.state(WorkspaceService.VIEWER_AGENCY, null, false);
        return state(request.getSession(), csrf);
    }

    private WorkspaceService.State state(HttpSession session, CsrfToken csrf) {
        String agency = agency(session);
        if (WorkspaceService.VIEWER_AGENCY.equals(agency)) workspaces.seed(agency);
        return workspaces.state(agency, csrf.getToken(), demoEnabled);
    }

    @PostMapping("/demo/start")
    WorkspaceService.State start(HttpServletRequest request, CsrfToken csrf) {
        if (!demoEnabled) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This workspace is read-only");
        HttpSession session = request.getSession();
        synchronized (session) {
            if (WorkspaceService.VIEWER_AGENCY.equals(agency(session))) {
                String agency = "demo-" + UUID.randomUUID();
                workspaces.seed(agency);
                request.changeSessionId();
                session.setAttribute(AGENCY, agency);
            }
        }
        return state(session, csrf);
    }

    @PostMapping("/shifts/{id}/cancel")
    WorkspaceService.State cancel(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        recovery.cancel(coordinator(session), id);
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/outreach")
    WorkspaceService.State outreach(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        recovery.outreach(coordinator(session), id);
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/approve")
    WorkspaceService.State approve(HttpSession session, CsrfToken csrf, @PathVariable UUID id,
                                   @Valid @RequestBody Approval command) {
        recovery.approve(coordinator(session), id, command.caregiverId());
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/escalate")
    WorkspaceService.State escalate(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        recovery.coordinatorEscalate(coordinator(session), id);
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/deadline")
    WorkspaceService.State deadline(HttpSession session, CsrfToken csrf, @PathVariable UUID id,
                                    @Valid @RequestBody Deadline command) {
        recovery.changeDeadline(coordinator(session), id, command.deadlineAt());
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/briefing")
    AiService.Briefing briefing(HttpSession session, @PathVariable UUID id) {
        return workspaces.briefing(coordinator(session), id);
    }

    @PostMapping("/offers/{id}/respond")
    WorkspaceService.State respond(HttpSession session, CsrfToken csrf, @PathVariable UUID id,
                                   @Valid @RequestBody Reply reply) {
        recovery.respond(coordinator(session), id, reply.text(), reply.eventId());
        return state(session, csrf);
    }

    @PostMapping("/caregivers")
    WorkspaceService.State caregiver(HttpSession session, CsrfToken csrf, @Valid @RequestBody NewCaregiver command) {
        var skills = command.skills().stream().map(String::strip).distinct().toList();
        if (skills.stream().anyMatch(skill -> skill.contains("|") || skill.isBlank())) {
            throw new IllegalArgumentException("Enter valid skills");
        }
        workspaces.caregiver(coordinator(session), command.name().strip(), String.join("|", skills), command.available());
        return state(session, csrf);
    }

    @PostMapping("/caregivers/{id}/availability")
    WorkspaceService.State availability(HttpSession session, CsrfToken csrf, @PathVariable UUID id,
                                       @Valid @RequestBody Availability command) {
        workspaces.availability(coordinator(session), id, command.available());
        return state(session, csrf);
    }

    @PostMapping("/shifts")
    WorkspaceService.State shift(HttpSession session, CsrfToken csrf, @Valid @RequestBody NewShift command) {
        workspaces.shift(coordinator(session), command.clientName().strip(), command.caregiverId(),
                command.startAt(), command.endAt(), command.requiredSkill().strip());
        return state(session, csrf);
    }

    @GetMapping("/policies/search")
    List<AiService.Citation> search(HttpSession session, @RequestParam String question) {
        if (question.isBlank() || question.length() > 500) throw new IllegalArgumentException("Enter a policy question up to 500 characters");
        return knowledge.retrieve(coordinator(session), question, 3);
    }

    @PostMapping("/policies")
    WorkspaceService.State ingest(HttpSession session, CsrfToken csrf, @Valid @RequestBody PolicyDraft draft) {
        knowledge.ingest(coordinator(session), draft.title().strip(), Integer.toString(draft.version()), draft.markdown());
        return state(session, csrf);
    }

    @PostMapping("/policies/{id}/approve")
    WorkspaceService.State approvePolicy(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        knowledge.approve(coordinator(session), id);
        return state(session, csrf);
    }

    @PostMapping("/policies/{id}/retire")
    WorkspaceService.State retirePolicy(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        knowledge.retire(coordinator(session), id);
        return state(session, csrf);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid(IllegalArgumentException error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The change conflicts with an existing record");
    }

    private static String agency(HttpSession session) {
        return session.getAttribute(AGENCY) instanceof String id ? id : WorkspaceService.VIEWER_AGENCY;
    }

    private String coordinator(HttpSession session) {
        String agency = agency(session);
        if (!demoEnabled || WorkspaceService.VIEWER_AGENCY.equals(agency)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A private coordinator workspace is required");
        }
        return agency;
    }

    record Approval(@NotNull UUID caregiverId) {}
    record Reply(@NotBlank @Size(max = 1000) String text, @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,80}") String eventId) {}
    record Deadline(@NotNull OffsetDateTime deadlineAt) {}
    record Availability(boolean available) {}
    record NewCaregiver(@NotBlank @Size(max = 160) String name,
                        @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 80) String> skills, boolean available) {}
    record NewShift(@NotBlank @Size(max = 160) String clientName, UUID caregiverId,
                    @NotNull @Future OffsetDateTime startAt, @NotNull OffsetDateTime endAt,
                    @NotBlank @Size(max = 80) String requiredSkill) {}
    record PolicyDraft(@NotBlank @Size(max = 240) String title, @Min(1) int version,
                       @NotBlank @Size(max = 30000) String markdown) {}
}
