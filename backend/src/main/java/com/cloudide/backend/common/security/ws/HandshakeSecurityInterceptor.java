package com.cloudide.backend.common.security.ws;

import com.cloudide.backend.common.security.OriginCheckFilter;
import com.cloudide.backend.common.security.access.ProjectAccess;
import com.cloudide.backend.common.security.access.ProjectAccessContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class HandshakeSecurityInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "ws.userId";
    public static final String ATTR_PROJECT_ID = "ws.projectId";
    public static final String ATTR_ROLE = "ws.role";

    private static final Pattern PROJECT_WS_PATH = Pattern.compile("^/ws/projects/([0-9a-fA-F-]{36})/.*$");

    private final OriginCheckFilter originCheckFilter;
    private final WsTicketService wsTicketService;
    private final ProjectAccess projectAccess;

    public HandshakeSecurityInterceptor(
            OriginCheckFilter originCheckFilter,
            WsTicketService wsTicketService,
            ProjectAccess projectAccess
    ) {
        this.originCheckFilter = originCheckFilter;
        this.wsTicketService = wsTicketService;
        this.projectAccess = projectAccess;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) {
        String origin = request.getHeaders().getFirst(HttpHeaders.ORIGIN);
        if (!originCheckFilter.isAllowedOrigin(origin)) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        Matcher matcher = PROJECT_WS_PATH.matcher(request.getURI().getPath());
        if (!matcher.matches()) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        UUID projectId;
        try {
            projectId = UUID.fromString(matcher.group(1));
        } catch (IllegalArgumentException ex) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        String ticket = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams()
                .getFirst("ticket");

        Optional<WsTicketService.TicketEntry> consumed = wsTicketService.consume(ticket, projectId);
        if (consumed.isEmpty()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        UUID userId = consumed.get().userId();
        try {
            ProjectAccessContext ctx = projectAccess.requireRead(projectId, userId);
            attributes.put(ATTR_USER_ID, userId);
            attributes.put(ATTR_PROJECT_ID, projectId);
            attributes.put(ATTR_ROLE, ctx.role());
            return true;
        } catch (RuntimeException ex) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception
    ) {
        // No-op
    }
}
