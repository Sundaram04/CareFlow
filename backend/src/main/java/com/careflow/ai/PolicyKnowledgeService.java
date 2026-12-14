package com.careflow.ai;

import java.util.List;
import java.util.UUID;

public interface PolicyKnowledgeService {
    UUID ingest(String agencyId, String title, String version, String markdown);
    void approve(String agencyId, UUID documentId);
    void retire(String agencyId, UUID documentId);
    List<AiService.Citation> retrieve(String agencyId, String question, int limit);
}
