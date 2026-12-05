package com.github.enerccio.llm.commons.protocol.auth;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * {@code GET /.well-known/oauth-authorization-server} (RFC 8414): where the endpoints are. The endpoints of the authorization code
 * grant ({@link AuthProtocol#AUTHORIZE}, {@link AuthProtocol#REGISTER}) and the lists that go with them are null on a server that does
 * not offer it.
 */
public record OAuthMetadata(@SerializedName("issuer") String issuer,
                            @SerializedName("device_authorization_endpoint") String deviceAuthorizationEndpoint,
                            @SerializedName("token_endpoint") String tokenEndpoint,
                            @SerializedName("grant_types_supported") List<String> grantTypesSupported,
                            @SerializedName("token_endpoint_auth_methods_supported") List<String> tokenEndpointAuthMethodsSupported,
                            @SerializedName("authorization_endpoint") String authorizationEndpoint,
                            @SerializedName("registration_endpoint") String registrationEndpoint,
                            @SerializedName("response_types_supported") List<String> responseTypesSupported,
                            @SerializedName("code_challenge_methods_supported") List<String> codeChallengeMethodsSupported,
                            @SerializedName("scopes_supported") List<String> scopesSupported) {

    /** The metadata of a server without the authorization code grant. */
    public OAuthMetadata(String issuer, String deviceAuthorizationEndpoint, String tokenEndpoint, List<String> grantTypesSupported,
                         List<String> tokenEndpointAuthMethodsSupported) {
        this(issuer, deviceAuthorizationEndpoint, tokenEndpoint, grantTypesSupported, tokenEndpointAuthMethodsSupported, null, null,
                null, null, null);
    }
}
