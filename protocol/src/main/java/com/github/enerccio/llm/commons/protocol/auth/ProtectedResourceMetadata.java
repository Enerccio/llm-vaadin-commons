package com.github.enerccio.llm.commons.protocol.auth;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * {@code GET /.well-known/oauth-protected-resource} (RFC 9728, {@link AuthProtocol#PROTECTED_RESOURCE_METADATA}): the HTTP API as a
 * resource, and the server whose tokens it takes.
 *
 * @param resource             the URL of the API ({@code <server>/api/v1}); a URL under it (the MCP endpoint) is the same resource
 * @param authorizationServers the issuer of the tokens, whose {@link OAuthMetadata} is at {@link AuthProtocol#OAUTH_METADATA}
 * @param scopesSupported      the scopes a client gets
 * @param bearerMethods        how a token is sent: {@code header}
 * @param resourceName         the name of the application
 */
public record ProtectedResourceMetadata(@SerializedName("resource") String resource,
                                        @SerializedName("authorization_servers") List<String> authorizationServers,
                                        @SerializedName("scopes_supported") List<String> scopesSupported,
                                        @SerializedName("bearer_methods_supported") List<String> bearerMethods,
                                        @SerializedName("resource_name") String resourceName) {
}
