package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.domain.service.command.BaseCommandScope;
import com.github.enerccio.llm.commons.domain.service.command.CommandContext;
import com.google.gson.JsonArray;

import java.util.Map;
import java.util.Set;

/**
 * What the commands of the HTTP API are aimed at, given by the application: the name of their collection in the paths, the list of
 * {@code GET /<collection>}, the scope of a command called for one of them ({@code POST /<collection>/{<item>}/commands/{name}}) or for
 * none, and the session point of a call. Without one (or with {@link #collection()} null) the API has no such calls and a command
 * runs in a scope of nothing. Other calls of the application (for example the folders its targets are kept in) are
 * {@link ApiRoute}s.
 */
public interface ApiTargets {

    /** No targets: the commands run in a scope that only answers questions with what the caller sent. */
    ApiTargets NONE = new ApiTargets() {
    };

    /**
     * The segment of the targets in the paths ({@code books}: {@code GET /books}, {@code POST /books/{book}/commands/{name}}); null
     * (the default) for no targets and none of these calls.
     */
    default String collection() {
        return null;
    }

    /** The name of one target, the path parameter in the description ({@code book}). */
    default String item() {
        return "target";
    }

    /** The group of the target calls in the description. */
    default String tag() {
        return "Commands";
    }

    /** The summary of {@code GET /<collection>} in the description. */
    default String listSummary() {
        return "The " + collection() + " of the user";
    }

    /** The description of {@code GET /<collection>}: what each entry has. */
    default String listDescription() {
        return "Each with at least its uuid and name.";
    }

    /** The query parameters {@code GET /<collection>} takes, name to description. */
    default Map<String, String> listQuery() {
        return Map.of();
    }

    /** Which of {@link #listQuery()} are true or false ({@link ApiRequest#flag}); the others are numbers. */
    default Set<String> listFlags() {
        return Set.of();
    }

    /** The description of the path parameter {@link #item()}. */
    default String itemDescription() {
        return "The uuid of one of GET /" + collection();
    }

    /** What running a command on a target means, for the description of {@code POST /<collection>/{<item>}/commands/{name}}. */
    default String runDescription() {
        return "The command runs in the scope of the " + item() + ".";
    }

    /**
     * The session point of a call, before the target is known; it gets the languages of the user.
     */
    default SessionPoint newSessionPoint() {
        return new SessionPoint();
    }

    /**
     * The targets of the user of the call (each with at least its {@code uuid} and {@code name}), for {@code GET /<collection>}.
     *
     * @param request the call, with its query ({@link #listQuery()})
     */
    default JsonArray list(ApiRequest request) throws Exception {
        return new JsonArray();
    }

    /**
     * The scope of a command of the call: aimed at the target with the uuid, or at none.
     *
     * @param uuid         the uuid of the target, null for none
     * @param sessionPoint the one {@link #newSessionPoint()} made for the call
     * @param confirm      the answer to every question the command asks, as the caller sent it
     * @throws ApiException 404 when there is no such target the user may use
     */
    default BaseCommandScope scope(String uuid, SessionPoint sessionPoint, boolean confirm) throws Exception {
        if (uuid != null) {
            throw new ApiException(404, "Not found: " + uuid);
        }
        return new BaseCommandScope() {
            @Override
            public boolean isAgent() {
                return false;
            }

            @Override
            public boolean confirm(CommandContext context, String question) {
                return confirm && !context.isTerminated();
            }
        };
    }
}
