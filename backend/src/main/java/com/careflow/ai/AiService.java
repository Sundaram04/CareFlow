package com.careflow.ai;

import java.util.List;

public interface AiService {
    ReplyInterpretation classifyReply(String text);
    Briefing brief(String agencyId, String caseFacts);

    enum Intent { ACCEPT, DECLINE, UNCERTAIN }
    record ReplyInterpretation(Intent intent, boolean reviewRequired, String rationale) {}
    record Citation(String documentId, String title, String version, String section, String excerpt) {}
    record Briefing(String text, List<Citation> citations, boolean reviewRequired) {}
}
