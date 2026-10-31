package com.taskflow.websocket;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.time.LocalDateTime;

@Controller
public class ChatController {

    private final SimpMessagingTemplate messagingTemplate;

    public ChatController(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/chat")
    public void sendMessage(ChatMessage message) {

        message.setTimestamp(LocalDateTime.now());

        String destination =
                "/topic/workspaces/" + message.getWorkspaceId() + "/messages";

        messagingTemplate.convertAndSend(destination, message);
    }
}