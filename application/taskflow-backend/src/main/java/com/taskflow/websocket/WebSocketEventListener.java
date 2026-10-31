package com.taskflow.websocket;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

@Component
public class WebSocketEventListener {

    @EventListener
    public void handleWebSocketConnectListener(
            SessionConnectEvent event) {

        String sessionId = event.getMessage()
                .getHeaders()
                .get("simpSessionId", String.class);

        System.out.println("User connected!");
        System.out.println("Session ID: " + sessionId);
    }

    @EventListener
    public void handleWebSocketDisconnectListener(
            SessionDisconnectEvent event) {

        String sessionId = event.getSessionId();

        System.out.println("User disconnected!");
        System.out.println("Session ID: " + sessionId);
    }
}