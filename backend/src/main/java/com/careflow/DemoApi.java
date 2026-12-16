package com.careflow;

import com.careflow.ai.AiService;
import com.careflow.ai.PolicyKnowledgeService;
import com.careflow.AgencyMembers.Member;
import com.careflow.AgencyMembers.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class DemoApi {
    private static final Logger log = LoggerFactory.getLogger(DemoApi.class);
    private static final String MEMBER = "careflow.member";
    private static final String DEMO_OWNER = "careflow.demoOwner";
    private final WorkspaceService workspaces;
    private final RecoveryService recovery;
    private final PolicyKnowledgeService knowledge;
    private final AgencyMembers members;
    private final boolean demoEnabled;

    DemoApi(WorkspaceService workspaces, RecoveryService recovery, PolicyKnowledgeService knowledge, AgencyMembers members,
            @Value("${careflow.demo.enabled}") boolean demoEnabled) {
        this.workspaces = workspaces;
        this.recovery = recovery;
        this.knowledge = knowledge;
        this.members = members;
        this.demoEnabled = demoEnabled;
    }

    @GetMapping("/demo/state")
    WorkspaceService.State readState(HttpServletRequest request, CsrfToken csrf) {
        if (!demoEnabled) return workspaces.state(WorkspaceService.VIEWER_AGENCY, null, false);
        return state(request.getSession(), csrf);
    }

    private WorkspaceService.State state(HttpSession session, CsrfToken csrf) {
        Member user = principal(session);
        if (user == null) {
            workspaces.seed(WorkspaceService.VIEWER_AGENCY);
            return workspaces.state(WorkspaceService.VIEWER_AGENCY, csrf.getToken(), demoEnabled);
        }
        List<Member> personas = user.agencyId().equals(session.getAttribute(DEMO_OWNER)) ? members.personas(user.agencyId()) : List.of();
        if (user.role() == Role.CAREGIVER) return workspaces.caregiverState(user, csrf.getToken(), personas);
        return workspaces.state(user.agencyId(), csrf.getToken(), demoEnabled).withAccess(user, personas);
    }

    @PostMapping("/demo/start")
    WorkspaceService.State start(HttpServletRequest request, CsrfToken csrf) {
        requireEnabled();
        HttpSession session = request.getSession();
        synchronized (session) {
            if (principal(session) == null) {
                Member coordinator = workspaces.startDemo();
                bind(request, coordinator);
                session.setAttribute(DEMO_OWNER, coordinator.agencyId());
            }
        }
        return state(session, csrf);
    }

    @PostMapping("/demo/persona")
    WorkspaceService.State persona(HttpServletRequest request, CsrfToken csrf, @Valid @RequestBody Persona change) {
        requireEnabled();
        HttpSession session = request.getSession();
        synchronized (session) {
            Member user = requireRole(session, Role.ADMIN, Role.COORDINATOR, Role.CAREGIVER);
            if (!user.agencyId().equals(session.getAttribute(DEMO_OWNER))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the demo creator can preview seeded roles");
            }
            Member next = members.personas(user.agencyId()).stream().filter(candidate -> candidate.id().equals(change.memberId()))
                    .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo persona not found"));
            bind(request, next);
            return state(session, csrf);
        }
    }

    @PostMapping("/account/accept")
    WorkspaceService.State accept(HttpServletRequest request, CsrfToken csrf, @Valid @RequestBody Redeem command) {
        requireEnabled();
        Member user = members.redeem(command.token(), command.password());
        request.getSession().removeAttribute(DEMO_OWNER);
        bind(request, user);
        return state(request.getSession(), csrf);
    }

    @PostMapping("/account/sign-in")
    WorkspaceService.State signIn(HttpServletRequest request, CsrfToken csrf, @Valid @RequestBody SignIn command) {
        requireEnabled();
        Member user = members.signIn(command.agencyId(), command.username(), command.password());
        request.getSession().removeAttribute(DEMO_OWNER);
        bind(request, user);
        return state(request.getSession(), csrf);
    }

    @PostMapping("/account/sign-out")
    WorkspaceService.State signOut(HttpServletRequest request, CsrfToken csrf) {
        requireEnabled();
        request.getSession().removeAttribute(MEMBER);
        request.getSession().removeAttribute(DEMO_OWNER);
        request.changeSessionId();
        return state(request.getSession(), csrf);
    }

    @GetMapping("/members")
    AgencyMembers.Directory directory(HttpSession session) {
        return members.directory(requireRole(session, Role.ADMIN).agencyId());
    }

    @PostMapping("/members/invitations")
    AgencyMembers.Invitation invite(HttpSession session, @Valid @RequestBody Invite command) {
        return members.invite(requireRole(session, Role.ADMIN), command.username(), command.name().strip(), command.role(), command.caregiverId());
    }

    @PostMapping("/members/{id}/role")
    AgencyMembers.Directory role(HttpSession session, @PathVariable UUID id, @Valid @RequestBody RoleChange command) {
        Member admin = requireRole(session, Role.ADMIN);
        members.changeRole(admin, id, command.role(), command.caregiverId());
        return members.directory(admin.agencyId());
    }

    @PostMapping("/members/{id}/revoke")
    AgencyMembers.Directory revoke(HttpSession session, @PathVariable UUID id) {
        Member admin = requireRole(session, Role.ADMIN);
        members.revoke(admin, id);
        return members.directory(admin.agencyId());
    }

    @PostMapping("/shifts/{id}/cancel")
    WorkspaceService.State cancel(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        recovery.cancel(coordinator(session), id);
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/outreach")
    WorkspaceService.State outreach(HttpSession session, CsrfToken csrf, @PathVariable UUID id,
                                    @RequestAttribute(RequestCorrelationFilter.REQUEST_ID) UUID requestId) {
        recovery.outreach(coordinator(session), id, requestId);
        log.info("Outreach request handled caseId={}", id);
        return state(session, csrf);
    }

    @PostMapping("/cases/{id}/approve")
    WorkspaceService.State approve(HttpSession session, CsrfToken csrf, @PathVariable UUID id,
                                   @Valid @RequestBody Approval command) {
        Member coordinator = requireRole(session, Role.COORDINATOR);
        recovery.approve(coordinator.agencyId(), id, command.caregiverId(), coordinator.name());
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
        Member caregiver = requireRole(session, Role.CAREGIVER);
        recovery.respondForCaregiver(caregiver.agencyId(), id, reply.text(), reply.eventId(), caregiver.caregiverId(), caregiver.name());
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
        return knowledge.retrieve(requireRole(session, Role.ADMIN, Role.COORDINATOR).agencyId(), question, 3);
    }

    @PostMapping("/policies")
    WorkspaceService.State ingest(HttpSession session, CsrfToken csrf, @Valid @RequestBody PolicyDraft draft) {
        knowledge.ingest(requireRole(session, Role.ADMIN).agencyId(), draft.title().strip(), Integer.toString(draft.version()), draft.markdown());
        return state(session, csrf);
    }

    @PostMapping("/policies/{id}/approve")
    WorkspaceService.State approvePolicy(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        knowledge.approve(requireRole(session, Role.ADMIN).agencyId(), id);
        return state(session, csrf);
    }

    @PostMapping("/policies/{id}/retire")
    WorkspaceService.State retirePolicy(HttpSession session, CsrfToken csrf, @PathVariable UUID id) {
        knowledge.retire(requireRole(session, Role.ADMIN).agencyId(), id);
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

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail databaseFailure(RuntimeException error) {
        log.atWarn().addKeyValue("errorType", error.getClass().getSimpleName()).log("Database operation failed");
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The workspace is temporarily unavailable");
    }

    private Member principal(HttpSession session) {
        return demoEnabled && session.getAttribute(MEMBER) instanceof UUID id ? members.current(id) : null;
    }

    private static void bind(HttpServletRequest request, Member member) {
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute(MEMBER, member.id());
    }

    private void requireEnabled() {
        if (!demoEnabled) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This workspace is read-only");
    }

    private Member requireRole(HttpSession session, Role... allowed) {
        Member user = principal(session);
        if (user == null || !List.of(allowed).contains(user.role())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your workspace role does not allow this action");
        }
        return user;
    }

    private String coordinator(HttpSession session) { return requireRole(session, Role.COORDINATOR).agencyId(); }

    record Persona(@NotNull UUID memberId) {}
    record Invite(@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9._-]{2,47}") String username,
                  @NotBlank @Size(max = 100) String name, @NotNull Role role, UUID caregiverId) {}
    record Redeem(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token, @NotBlank @Size(min = 12, max = 72) String password) {}
    record SignIn(@NotBlank @Pattern(regexp = "demo-[0-9a-f-]{36}") String agencyId,
                  @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{2,47}") String username,
                  @NotBlank @Size(min = 12, max = 72) String password) {}
    record RoleChange(@NotNull Role role, UUID caregiverId) {}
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
