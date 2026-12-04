package tf.dpi.analysis.service;

import java.util.Locale;
import java.util.regex.Pattern;

import tf.dpi.analysis.dto.LogAnalysisRequest;

final class LogInvestigationIntentRouter {

    private static final Pattern GREETING =
            Pattern.compile("^(hi|hello|hey|good\\s+(morning|afternoon|evening))!?$");
    private static final Pattern CASUAL =
            Pattern.compile("^(thanks?|thank you|how are you|what can you do|help|hi|hello|hey)[\\p{Punct}\\s]*$");
    private static final Pattern AMBIGUOUS_ERROR_CHECK =
            Pattern.compile("^(did|do|can|could|would)\\s+(you\\s+)?(find|see|check|detect|show|help)\\b.*(error|problem|issue|incident|failure).*");
    private static final Pattern DATABASE_ISSUE =
            Pattern.compile(".*\\b(?:db|database|databases|postgres|postgresql)\\b.*\\b(?:issue|problem|error|failure|outage|down|unavailable|slow|timeout)\\b.*"
                    + "|.*\\b(?:issue|problem|error|failure|outage|down|unavailable|slow|timeout)\\b.*\\b(?:db|database|databases|postgres|postgresql)\\b.*");
    private static final Pattern SYSTEM_KNOWLEDGE =
            Pattern.compile(".*(database|databases|db|postgres|postgresql|elasticsearch|kibana|pgvector|ollama|vector search|data source|data store|where.*search|what.*stores?|architecture).*");
    private static final Pattern RESPONSE_TIME =
            Pattern.compile(".*\\b(?:response[ -]times?|latenc(?:y|ies)|duration|elapsed time|p\\d{2})\\b.*");

    private LogInvestigationIntentRouter() {
    }

    static boolean isConversational(LogAnalysisRequest request) {
        if (hasExplicitAnalysisContext(request)) {
            return false;
        }

        String normalized = request.question().trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
        if (GREETING.matcher(normalized).matches()
                || CASUAL.matcher(normalized).matches()) {
            return true;
        }
        if (DATABASE_ISSUE.matcher(normalized).matches()) {
            return false;
        }
        if (AMBIGUOUS_ERROR_CHECK.matcher(normalized).matches()) {
            return true;
        }

        return !looksLikeLogInvestigation(normalized);
    }

    private static boolean hasExplicitAnalysisContext(LogAnalysisRequest request) {
        return request.serviceName() != null
                || request.logLevel() != null
                || request.errorType() != null
                || request.traceId() != null
                || request.sourceIndex() != null
                || request.startTime() != null
                || request.endTime() != null;
    }

    private static boolean looksLikeLogInvestigation(String question) {
        return question.contains("log")
                || question.contains("trace")
                || question.contains("index")
                || question.contains("investigat")
                || question.contains("analy")
                || question.contains("diagnos")
                || question.contains("troubleshoot")
                || question.contains("debug")
                || question.contains("check")
                || question.contains("inspect")
                || question.contains("review")
                || question.contains("error")
                || question.contains("exception")
                || question.contains("fail")
                || question.contains("outage")
                || question.contains("crash")
                || question.contains("timeout")
                || question.contains("latency")
                || RESPONSE_TIME.matcher(question).matches()
                || question.contains("slow")
                || question.contains("degrad")
                || question.contains("root cause")
                || question.contains("what happened")
                || question.contains("database")
                || question.contains("connection")
                || question.contains("retri")
                || question.contains("incident");
    }
}
