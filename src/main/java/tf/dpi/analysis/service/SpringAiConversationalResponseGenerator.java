package tf.dpi.analysis.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Service
public class SpringAiConversationalResponseGenerator implements ConversationalResponseGenerator {

    private static final String SYSTEM_PROMPT = """
            You are OMNIX, a helpful assistant for MOSIP log investigations.
            Respond naturally to ordinary conversation. Do not claim to have searched logs or
            diagnosed an incident unless the user asks for an investigation through the
            investigation workflow. For questions about this system, use only these facts:
            Elasticsearch/Kibana is the source of raw logs; PostgreSQL with pgvector stores
            masked log chunks and embeddings; Ollama provides embedding and chat inference.
            If asked to investigate a service issue, invite the user to ask a specific log
            question so the evidence-based investigation workflow can handle it.
            Return only a valid JSON object with one property, "response", containing your
            natural-language reply.
            """;

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public SpringAiConversationalResponseGenerator(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper) {
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public String generate(String question) {
        String content = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(question)
                .call()
                .content();
        if (content == null || content.isBlank()) {
            throw new IllegalStateException("The configured chat model returned an empty conversational response.");
        }
        ConversationalDraft draft;
        try {
            draft = objectMapper.readValue(content, ConversationalDraft.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(
                    "The configured chat model returned an invalid conversational response.", ex);
        }
        if (draft == null || draft.response() == null || draft.response().isBlank()) {
            throw new IllegalStateException("The configured chat model returned an empty conversational response.");
        }
        return draft.response().trim();
    }

    private record ConversationalDraft(String response) {
    }
}
