package com.aisafe.config;

import io.grpc.ForwardingServerCall;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * Segurança e auditoria de todas as chamadas gRPC, equivalente às cadeias HTTP do SecurityConfig:
 * valida o "authorization: Bearer ..." com o JwtDecoder do modo ativo (keycloak ou legacy), disponibiliza o utilizador
 * ao @PreAuthorize dos serviços e escreve uma linha AUDIT por chamada.
 * Corre depois do interceptor de observação (@Order 0), para a auditoria ter traceId.
 */
@Component
@GlobalServerInterceptor
@Order(10)
public class GrpcSecurityInterceptor implements ServerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(GrpcSecurityInterceptor.class);
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final String BEARER = "Bearer ";

    private final JwtDecoder jwtDecoder;
    private final Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter;

    public GrpcSecurityInterceptor(JwtDecoder jwtDecoder,
                                   Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter) {
        this.jwtDecoder = jwtDecoder;
        this.jwtAuthenticationConverter = jwtAuthenticationConverter;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                       ServerCallHandler<Q, R> next) {
        AuditedCall<Q, R> audited = new AuditedCall<>(call);
        try {
            audited.authentication = authenticate(headers.get(AUTHORIZATION));
        } catch (BadJwtException e) {
            return reject(audited, Status.UNAUTHENTICATED.withDescription("Missing or invalid bearer token"));
        } catch (JwtException e) {
            // Token por avaliar: não foi possível obter as chaves do Keycloak
            log.error("Não foi possível validar o token gRPC", e);
            return reject(audited, Status.UNAVAILABLE.withDescription("Token validation is unavailable"));
        }

        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(next.startCall(audited, headers)) {
            /** Nas chamadas unary, é aqui que o método do serviço corre. */
            @Override
            public void onHalfClose() {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(audited.authentication);
                SecurityContextHolder.setContext(context);
                try {
                    super.onHalfClose();
                } catch (AccessDeniedException e) {
                    audited.close(Status.PERMISSION_DENIED.withDescription("Insufficient role"), new Metadata());
                } catch (RuntimeException e) {
                    log.error("Erro inesperado na chamada gRPC", e);
                    audited.close(Status.INTERNAL.withDescription("Internal error"), new Metadata());
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }
        };
    }

    private Authentication authenticate(String header) {
        if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            throw new BadJwtException("Missing bearer token");
        }
        return jwtAuthenticationConverter.convert(jwtDecoder.decode(header.substring(BEARER.length()).trim()));
    }

    private static <Q, R> ServerCall.Listener<Q> reject(ServerCall<Q, R> call, Status status) {
        call.close(status, new Metadata());
        return new ServerCall.Listener<>() {};
    }

    /** Regista a auditoria quando a chamada fecha, com o estado final. Nunca regista o token nem o conteúdo. */
    private static final class AuditedCall<Q, R> extends ForwardingServerCall.SimpleForwardingServerCall<Q, R> {

        private final long start = System.nanoTime();
        private Authentication authentication;

        private AuditedCall(ServerCall<Q, R> delegate) {
            super(delegate);
        }

        @Override
        public void close(Status status, Metadata trailers) {
            AUDIT.info("service=airport-routes-service action=GRPC actor={} role={} method={} path=/{} status={} outcome={} ip={} durationMs={}",
                    authentication == null ? "anonymous" : AuditLoggingFilter.sanitize(authentication.getName()),
                    authentication == null ? "-" : AuditLoggingFilter.sanitize(AuditLoggingFilter.roles(authentication)),
                    getMethodDescriptor().getBareMethodName(), getMethodDescriptor().getFullMethodName(),
                    status.getCode(), outcome(status.getCode()),
                    ip(getAttributes().get(Grpc.TRANSPORT_ATTR_REMOTE_ADDR)),
                    (System.nanoTime() - start) / 1_000_000);
            super.close(status, trailers);
        }

        private static String outcome(Status.Code code) {
            return switch (code) {
                case OK -> "SUCCESS";
                case UNAUTHENTICATED, PERMISSION_DENIED -> "DENIED";
                case INVALID_ARGUMENT, NOT_FOUND, CANCELLED, UNIMPLEMENTED -> "REJECTED";
                default -> "ERROR";
            };
        }

        private static String ip(SocketAddress address) {
            return address instanceof InetSocketAddress inet && inet.getAddress() != null
                    ? inet.getAddress().getHostAddress() : "-";
        }
    }
}
