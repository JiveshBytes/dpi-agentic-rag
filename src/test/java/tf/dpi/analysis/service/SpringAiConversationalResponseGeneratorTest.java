package tf.dpi.analysis.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import com.fasterxml.jackson.databind.ObjectMapper;

class SpringAiConversationalResponseGeneratorTest {

    @Test
    void generatesAndTrimsConversationalResponse() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient chatClient = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user("How are you?")).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.content()).thenReturn("{\"response\":\"  Doing well! How can I help?  \"}");
        SpringAiConversationalResponseGenerator generator =
                new SpringAiConversationalResponseGenerator(builder, new ObjectMapper());

        assertEquals("Doing well! How can I help?", generator.generate("How are you?"));
        verify(request).system(anyString());
    }

    @Test
    void rejectsEmptyModelResponse() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient chatClient = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.content()).thenReturn("{\"response\":\" \"}");
        SpringAiConversationalResponseGenerator generator =
                new SpringAiConversationalResponseGenerator(builder, new ObjectMapper());

        assertThrows(IllegalStateException.class, () -> generator.generate("Hi"));
    }
}
