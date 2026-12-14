package com.careflow;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AgencyMembers {
    enum Role { ADMIN, COORDINATOR, CAREGIVER }

    record Member(UUID id, String agencyId, String username, String name, Role role, UUID caregiverId,
                  String status, boolean demoPersona) {}
    record AccessEvent(String actor, String action, String subject, OffsetDateTime at) {}
    record Directory(List<Member> members, List<AccessEvent> events) {}
    record Invitation(Member member, String token, OffsetDateTime expiresAt) {}
    private record Login(Member member, String passwordHash) {}

    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());
    private final Semaphore passwordSlots = new Semaphore(4);

    AgencyMembers(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public Member seedPersonas(String agency) {
        seed(agency, "admin", "Demo Agency Admin", Role.ADMIN, null);
        Member coordinator = seed(agency, "coordinator", "Demo Coordinator", Role.COORDINATOR, null);
        seed(agency, "jordan", "Jordan Lee", Role.CAREGIVER, caregiver(agency, "Jordan Lee"));
        seed(agency, "sam", "Sam Rivera", Role.CAREGIVER, caregiver(agency, "Sam Rivera"));
        seed(agency, "maya", "Maya Chen", Role.CAREGIVER, caregiver(agency, "Maya Chen"));
        return coordinator;
    }

    private UUID caregiver(String agency, String name) {
        return jdbc.queryForObject("SELECT id FROM caregiver WHERE agency_id=? AND name=?", UUID.class, agency, name);
    }

    private Member seed(String agency, String username, String name, Role role, UUID caregiver) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO agency_member(id,agency_id,username,display_name,role,caregiver_id,status,demo_persona)
                VALUES (?,?,?,?,?,?,'ACTIVE',true)
                """, id, agency, username, name, role.name(), caregiver);
        return new Member(id, agency, username, name, role, caregiver, "ACTIVE", true);
    }

    Member current(UUID id) {
        return jdbc.query("""
                SELECT m.* FROM agency_member m JOIN agency a ON a.id=m.agency_id
                WHERE m.id=? AND m.status='ACTIVE' AND a.demo_expires_at > now()
                """, AgencyMembers::member, id).stream().findFirst().orElse(null);
    }

    List<Member> personas(String agency) {
        return jdbc.query("""
                SELECT * FROM agency_member WHERE agency_id=? AND demo_persona AND status='ACTIVE'
                ORDER BY CASE role WHEN 'ADMIN' THEN 0 WHEN 'COORDINATOR' THEN 1 ELSE 2 END, display_name
                """, AgencyMembers::member, agency);
    }

    Directory directory(String agency) {
        return new Directory(jdbc.query("SELECT * FROM agency_member WHERE agency_id=? ORDER BY display_name,username",
                AgencyMembers::member, agency), jdbc.query("""
                SELECT actor,action,subject,at FROM agency_access_event WHERE agency_id=? ORDER BY id DESC LIMIT 40
                """, (rs, n) -> new AccessEvent(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getObject(4, OffsetDateTime.class)), agency));
    }

    @Transactional
    public Invitation invite(Member admin, String username, String name, Role role, UUID assigned) {
        String agency = admin.agencyId();
        lockAgency(agency);
        int count = jdbc.queryForObject("SELECT count(*) FROM agency_member WHERE agency_id=?", Integer.class, agency);
        if (count >= 30) throw problem(HttpStatus.TOO_MANY_REQUESTS, "This demo workspace has reached its member limit");
        validateAssignment(agency, role, assigned);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID id = UUID.randomUUID();
        OffsetDateTime expiry = jdbc.queryForObject("""
                INSERT INTO agency_member(id,agency_id,username,display_name,role,caregiver_id,status,invite_hash,invite_expires_at)
                VALUES (?,?,?,?,?,?,'PENDING',?,now() + interval '30 minutes') RETURNING invite_expires_at
                """, OffsetDateTime.class, id, agency, username, name, role.name(), assigned, hash(token));
        audit(agency, admin.name(), "INVITED", username);
        return new Invitation(new Member(id, agency, username, name, role, assigned, "PENDING", false), token, expiry);
    }

    @Transactional
    public Member redeem(String token, String password) {
        String digest = hash(token);
        String agency = jdbc.query("""
                SELECT agency_id FROM agency_member WHERE invite_hash=? AND status='PENDING' AND invite_expires_at>now()
                """, (rs, n) -> rs.getString(1), digest).stream().findFirst().orElseThrow(AgencyMembers::invalidInvite);
        String passwordHash = withPasswordSlot(() -> passwords.encode(validPassword(password)));
        lockAgency(agency);
        Member joined = jdbc.query("""
                UPDATE agency_member SET status='ACTIVE', password_hash=?, invite_hash=NULL, invite_expires_at=NULL
                WHERE agency_id=? AND invite_hash=? AND status='PENDING' AND invite_expires_at>now() RETURNING *
                """, AgencyMembers::member, passwordHash, agency, digest).stream().findFirst().orElseThrow(AgencyMembers::invalidInvite);
        audit(agency, joined.name(), "INVITE_ACCEPTED", joined.username());
        return joined;
    }

    Member signIn(String agency, String username, String password) {
        Login login = jdbc.query("""
                SELECT m.* FROM agency_member m JOIN agency a ON a.id=m.agency_id
                WHERE m.agency_id=? AND m.username=? AND m.status='ACTIVE'
                  AND m.password_hash IS NOT NULL AND a.demo_expires_at > now()
                """, (rs, n) -> new Login(member(rs, n), rs.getString("password_hash")),
                agency, username.toLowerCase(Locale.ROOT)).stream().findFirst().orElse(null);
        boolean matches = withPasswordSlot(() -> passwords.matches(validPassword(password), login == null ? dummyHash : login.passwordHash()));
        if (!matches || login == null) throw problem(HttpStatus.UNAUTHORIZED, "Workspace, username, or password is incorrect");
        return login.member();
    }

    @Transactional
    public void changeRole(Member admin, UUID id, Role role, UUID caregiverId) {
        lockAgency(admin.agencyId());
        validateAssignment(admin.agencyId(), role, caregiverId);
        var changed = jdbc.query("""
                UPDATE agency_member SET role=?, caregiver_id=? WHERE agency_id=? AND id=? AND NOT demo_persona
                  AND status='ACTIVE' AND id <> ? RETURNING username
                """, (rs, n) -> rs.getString(1), role.name(), caregiverId, admin.agencyId(), id, admin.id());
        if (changed.isEmpty()) throw problem(HttpStatus.NOT_FOUND, "Editable member not found");
        audit(admin.agencyId(), admin.name(), "ROLE_CHANGED", changed.getFirst());
    }

    @Transactional
    public void revoke(Member admin, UUID id) {
        lockAgency(admin.agencyId());
        var changed = jdbc.query("""
                UPDATE agency_member SET status='REVOKED', invite_hash=NULL, invite_expires_at=NULL, password_hash=NULL
                WHERE agency_id=? AND id=? AND NOT demo_persona AND status<>'REVOKED' AND id <> ? RETURNING username
                """, (rs, n) -> rs.getString(1), admin.agencyId(), id, admin.id());
        if (changed.isEmpty()) throw problem(HttpStatus.NOT_FOUND, "Revocable member not found");
        audit(admin.agencyId(), admin.name(), "ACCESS_REVOKED", changed.getFirst());
    }

    private void lockAgency(String agency) {
        if (jdbc.queryForList("SELECT id FROM agency WHERE id=? AND demo_expires_at>now() FOR UPDATE", agency).isEmpty()) {
            throw problem(HttpStatus.GONE, "This demo workspace has expired");
        }
    }

    private void validateAssignment(String agency, Role role, UUID id) {
        if ((role == Role.CAREGIVER) != (id != null)) throw problem(HttpStatus.BAD_REQUEST, "Choose a caregiver record for the caregiver role only");
        if (id != null && jdbc.queryForList("SELECT id FROM caregiver WHERE agency_id=? AND id=?", agency, id).isEmpty()) {
            throw problem(HttpStatus.NOT_FOUND, "Caregiver not found");
        }
    }

    private void audit(String agency, String actor, String action, String subject) {
        jdbc.update("INSERT INTO agency_access_event(agency_id,actor,action,subject) VALUES (?,?,?,?)",
                agency, actor, action, subject);
    }

    private static Member member(ResultSet rs, int row) throws SQLException {
        return new Member(rs.getObject("id", UUID.class), rs.getString("agency_id"), rs.getString("username"),
                rs.getString("display_name"), Role.valueOf(rs.getString("role")), rs.getObject("caregiver_id", UUID.class),
                rs.getString("status"), rs.getBoolean("demo_persona"));
    }

    private static String validPassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw problem(HttpStatus.BAD_REQUEST, "Password exceeds 72 UTF-8 bytes");
        }
        return password;
    }

    private <T> T withPasswordSlot(java.util.function.Supplier<T> action) {
        if (!passwordSlots.tryAcquire()) throw problem(HttpStatus.TOO_MANY_REQUESTS, "Too many sign-in attempts are in progress");
        try { return action.get(); }
        finally { passwordSlots.release(); }
    }

    private static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }

    private static ResponseStatusException invalidInvite() { return problem(HttpStatus.NOT_FOUND, "Invitation expired, revoked, or already used"); }
    private static ResponseStatusException problem(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
