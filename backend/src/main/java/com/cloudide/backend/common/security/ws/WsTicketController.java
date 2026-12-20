package com.cloudide.backend.common.security.ws;

import com.cloudide.backend.common.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping(path = "/api/v1/ws-ticket", produces = MediaType.APPLICATION_JSON_VALUE)
public class WsTicketController {

    private final WsTicketService wsTicketService;
    private final CurrentUser currentUser;

    public WsTicketController(WsTicketService wsTicketService, CurrentUser currentUser) {
        this.wsTicketService = wsTicketService;
        this.currentUser = currentUser;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<WsTicketResponse> createTicket(@Valid @RequestBody WsTicketRequest req) {
        WsTicketService.IssuedTicket issued = wsTicketService.issue(currentUser.requireId(), req.projectId());
        return ResponseEntity.ok(new WsTicketResponse(issued.ticket(), issued.expiresAt()));
    }

    public record WsTicketRequest(@NotNull UUID projectId) {}

    public record WsTicketResponse(String ticket, Instant expiresAt) {}
}
