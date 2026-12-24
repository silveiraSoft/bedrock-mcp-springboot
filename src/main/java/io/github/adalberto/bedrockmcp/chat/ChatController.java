package io.github.adalberto.bedrockmcp.chat;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Natural-language endpoint consumed by the frontends through API Gateway. */
@Tag(name = "Chat", description = "Natural language over the REST API: guardrail (input) -> LLM with tools -> REST API -> guardrail (output).")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @Operation(summary = "Ask in natural language", description = "Send conversationId back to continue a conversation. The answer may be a guardrail-blocked message (see guardrail field).")
    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        return chatService.chat(request);
    }
}
