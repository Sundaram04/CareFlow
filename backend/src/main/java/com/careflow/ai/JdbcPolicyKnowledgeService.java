package com.careflow.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JdbcPolicyKnowledgeService implements PolicyKnowledgeService {
    private static final Pattern UNSAFE_PASSAGE = Pattern.compile(
            "(?i)ignore (all|the|any|previous)|system prompt|override (the |all )?instructions|reveal (a |the |your )?secret");
    private final JdbcTemplate jdbc;
    private final EmbeddingGateway embeddings;

    public JdbcPolicyKnowledgeService(JdbcTemplate jdbc, EmbeddingGateway embeddings) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
    }

    @Override
    @Transactional
    public UUID ingest(String agencyId, String title, String version, String markdown) {
        List<Chunk> passages = chunks(markdown);
        if (passages.isEmpty() || passages.size() > 60) {
            throw new IllegalArgumentException("Policy must contain between 1 and 60 text passages");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO policy_document(id,agency_id,title,version,status,content) VALUES (?,?,?,?,'DRAFT',?)",
                id, agencyId, title, Integer.parseInt(version), markdown);
        for (Chunk chunk : passages) {
            jdbc.update("""
                    INSERT INTO policy_chunk(id,document_id,agency_id,section,content,embedding,embedding_profile)
                    VALUES (?,?,?,?,?,?::vector,?)
                    """, UUID.randomUUID(), id, agencyId, chunk.section(), chunk.content(),
                    EmbeddingGateway.pgVector(embeddings.embed(chunk.section() + " " + chunk.content())), embeddings.profile());
        }
        return id;
    }

    @Override
    @Transactional
    public void approve(String agencyId, UUID documentId) {
        jdbc.queryForObject("SELECT id FROM agency WHERE id=? FOR UPDATE", String.class, agencyId);
        var drafts = jdbc.queryForList("""
                SELECT title,version FROM policy_document WHERE id=? AND agency_id=? AND status='DRAFT'
                """, documentId, agencyId);
        if (drafts.isEmpty()) throw missingDocument();
        String title = (String) drafts.getFirst().get("title");
        int version = (Integer) drafts.getFirst().get("version");
        var newer = jdbc.queryForObject("""
                SELECT count(*) FROM policy_document WHERE agency_id=? AND lower(title)=lower(?)
                  AND version>=? AND id<>? AND status IN ('APPROVED','RETIRED')
                """, Integer.class, agencyId, title, version, documentId);
        if (newer != null && newer > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "A newer policy version has already been approved");
        jdbc.update("""
                UPDATE policy_document SET status='RETIRED'
                WHERE agency_id=? AND lower(title)=lower(?) AND status='APPROVED'
                """, agencyId, title);
        jdbc.update("UPDATE policy_document SET status='APPROVED' WHERE agency_id=? AND id=?", agencyId, documentId);
    }

    @Override
    @Transactional
    public void retire(String agencyId, UUID documentId) {
        jdbc.queryForObject("SELECT id FROM agency WHERE id=? FOR UPDATE", String.class, agencyId);
        int updated = jdbc.update("""
                UPDATE policy_document SET status='RETIRED' WHERE id=? AND agency_id=? AND status='APPROVED'
                """, documentId, agencyId);
        if (updated != 1) throw missingDocument();
    }

    @Override
    public List<AiService.Citation> retrieve(String agencyId, String question, int limit) {
        if (limit < 1 || limit > 10) throw new IllegalArgumentException("Limit must be 1 to 10");
        String vector = EmbeddingGateway.pgVector(embeddings.embed(question));
        double distance = embeddings.semanticModelConfigured() ? 0.55 : 0.72;
        return jdbc.query("""
                WITH allowed AS MATERIALIZED (
                    SELECT c.id, d.id AS document_id, d.title, d.version, c.section, c.content, c.embedding
                    FROM policy_chunk c JOIN policy_document d ON d.id=c.document_id AND d.agency_id=c.agency_id
                    WHERE c.agency_id=? AND d.status='APPROVED' AND c.embedding_profile=?
                      AND vector_dims(c.embedding)=vector_dims(?::vector)
                )
                SELECT document_id,title,version,section,content
                FROM allowed WHERE (embedding <=> ?::vector)<=?
                ORDER BY embedding <=> ?::vector, id LIMIT ?
                """, (rs, n) -> new AiService.Citation(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5)), agencyId, embeddings.profile(), vector, vector, distance, vector, limit)
                .stream().filter(citation -> !UNSAFE_PASSAGE.matcher(citation.excerpt()).find()).toList();
    }

    private static ResponseStatusException missingDocument() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Policy version unavailable in this state");
    }

    private static List<Chunk> chunks(String markdown) {
        List<Chunk> result = new ArrayList<>();
        String section = "Introduction";
        StringBuilder paragraph = new StringBuilder();
        for (String line : markdown.split("\\R")) {
            if (line.startsWith("#")) {
                flush(result, section, paragraph);
                String heading = line.replaceFirst("^#+\\s*", "").strip();
                section = heading.isEmpty() ? "Untitled section" : heading.substring(0, Math.min(240, heading.length()));
            } else if (line.isBlank()) {
                flush(result, section, paragraph);
            } else {
                paragraph.append(line).append(' ');
            }
        }
        flush(result, section, paragraph);
        return result;
    }

    private static void flush(List<Chunk> out, String section, StringBuilder paragraph) {
        String content = paragraph.toString().strip();
        for (int start = 0; start < content.length(); start += 800) {
            out.add(new Chunk(section, content.substring(start, Math.min(start + 800, content.length()))));
        }
        paragraph.setLength(0);
    }

    private record Chunk(String section, String content) {}
}
