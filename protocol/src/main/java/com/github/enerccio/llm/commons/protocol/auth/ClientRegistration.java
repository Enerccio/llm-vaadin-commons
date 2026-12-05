package com.github.enerccio.llm.commons.protocol.auth;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * {@code POST /oauth/register} (RFC 7591, {@link AuthProtocol#REGISTER}): the client as the server registered it. A public client:
 * no secret, {@code token_endpoint_auth_method} {@code none}, PKCE at the token endpoint.
 *
 * @param clientIdIssuedAt seconds since 1970
 */
public record ClientRegistration(@SerializedName("client_id") String clientId,
                                 @SerializedName("client_id_issued_at") long clientIdIssuedAt,
                                 @SerializedName("client_name") String clientName,
                                 @SerializedName("redirect_uris") List<String> redirectUris,
                                 @SerializedName("grant_types") List<String> grantTypes,
                                 @SerializedName("response_types") List<String> responseTypes,
                                 @SerializedName("token_endpoint_auth_method") String tokenEndpointAuthMethod) {
}
