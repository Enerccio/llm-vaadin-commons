package com.github.enerccio.llm.commons.api;

import org.apache.commons.lang3.StringUtils;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * What the server's configuration says about the HTTP API and the login of clients; the administrator's choices are
 * {@link com.github.enerccio.llm.commons.domain.security.model.ApiAccess}. The application declares the bean (name
 * {@code apiConfiguration}) and fills it from its properties, for example {@code <id>.api.no-auth}, {@code <id>.api.no-auth-user},
 * {@code <id>.api.public-url} and {@code <id>.api.local-socket}; without the bean the defaults apply (all off).
 * <p>
 * {@link #isNoAuth() No auth} is for development and localhost setups: a call without credentials then acts as
 * {@link #getNoAuthUser()} (the first administrator when not set), when it is the server's own ({@link ApiCallOrigin#isOwn}: not
 * of a page of another site, and sent to a loopback name, an IP address or the host of {@link #getPublicUrl()}).
 */
public class ApiConfiguration {

    private boolean noAuth;
    private String noAuthUser;
    private String publicUrl;
    private Path localSocket;

    /** Whether a call without credentials that is the server's own ({@link ApiCallOrigin#isOwn}) is let in, as {@link #getNoAuthUser()}. */
    public boolean isNoAuth() {
        return noAuth;
    }

    /** Sets whether a call without credentials is let in. */
    public void setNoAuth(boolean noAuth) {
        this.noAuth = noAuth;
    }

    /**
     * The login a call without credentials acts as, and the user a client on the server's own machine gets a token for; null for the
     * first administrator.
     */
    public String getNoAuthUser() {
        return noAuthUser;
    }

    /** Sets the login of {@link #getNoAuthUser()}; blank for the first administrator. */
    public void setNoAuthUser(String noAuthUser) {
        this.noAuthUser = StringUtils.defaultIfBlank(StringUtils.strip(noAuthUser), null);
    }

    /**
     * The Unix domain socket the server also listens on (a desktop launcher opens it in the data folder), null for none. A call that
     * arrives on it ({@link #isLocalSocket}) is from the server's own machine: it may fetch a token with no key and no login
     * ({@code POST /oauth/local}). Only the user who may open the socket's folder reaches it, and no web page can.
     */
    public Path getLocalSocket() {
        return localSocket;
    }

    /** Sets the path of the local socket; blank for none. */
    public void setLocalSocket(String localSocket) {
        String path = StringUtils.defaultIfBlank(StringUtils.strip(localSocket), null);
        this.localSocket = path == null ? null : Path.of(path).toAbsolutePath().normalize();
    }

    /**
     * Whether a call arrived on the local socket: Jetty gives such a call no port and the path of the socket as its local address (a
     * TCP call always has both), so a client that connected any other way cannot make it up.
     *
     * @param localAddress {@code ServletRequest.getLocalAddr()}
     * @param localPort    {@code ServletRequest.getLocalPort()}
     */
    public boolean isLocalSocket(String localAddress, int localPort) {
        if (localSocket == null || localPort != -1 || StringUtils.isBlank(localAddress)) {
            return false;
        }
        try {
            return localSocket.equals(Path.of(localAddress).toAbsolutePath().normalize());
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /** The URL the server is reached at from outside ({@code https://app.example.com}), null to take it from the call. */
    public String getPublicUrl() {
        return publicUrl;
    }

    /** Sets {@link #getPublicUrl()}; blank to take it from the call. */
    public void setPublicUrl(String publicUrl) {
        String url = StringUtils.defaultIfBlank(StringUtils.strip(publicUrl), null);
        this.publicUrl = url == null ? null : StringUtils.removeEnd(url, "/");
    }

    /** The URL of the server for links: {@link #getPublicUrl()}, else the one the call came to. */
    public String baseUrl(String fromCall) {
        return publicUrl != null ? publicUrl : StringUtils.removeEnd(fromCall, "/");
    }
}
