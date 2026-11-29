package com.github.enerccio.llm.commons.domain.service.gpu;

import com.github.enerccio.llm.commons.domain.model.impl.GpuStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes the HTTP request of a {@link GpuStep}. The administrator set the step up, so any address is allowed (the servers are usually on the
 * local network). The answer is read up to a small limit and thrown away; the status says whether it went well.
 */
public final class GpuStepRunner {

    private static final Logger log = LoggerFactory.getLogger(GpuStepRunner.class);

    /** A step answers with little; a longer answer is an error page, it is not read. */
    private static final int MAX_ANSWER_BYTES = 1024 * 1024;

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** {@code {{name}}} or {@code {{name | filter | filter:argument}}} in a step, spaces inside the braces allowed. */
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)((?:\\s*\\|\\s*[A-Za-z]+(?::[^|}]*)?)*)\\s*}}");

    /** A step as it is run: a copy that does not need the database. */
    public record Step(String name, String url, String method, String headers, String body, int timeoutSeconds, int waitSeconds) {

        /** The step of the arbiter for a stored step. */
        public static Step of(GpuStep step) {
            return new Step(step.getName(), step.getUrl(), step.getMethod(), step.getHeaders(), step.getBody(), step.effectiveTimeoutSeconds(),
                    step.effectiveWaitSeconds());
        }

        /**
         * The step with the variables of a job filled in ({@code {{model}}}, {@code {{lock}}}, see {@code GpuService}) in its name, address,
         * headers and body; a variable the job does not have becomes empty. The filters change a value: {@code strip:prefix} (removes the
         * prefix when the value starts with it, {@code {{model | strip:openai/}}}), {@code last} (what follows the last {@code /}),
         * {@code json} (escaped for a JSON string) and {@code url} (encoded for an address); an unknown filter is ignored (with a warning in
         * the log).
         * <p>
         * A value can't change the request around it: control characters (a line break) are removed in the name, the address and the
         * headers; in the address every character but letters, digits, {@code -._~/:@} is percent-encoded unless the {@code url} filter
         * did it; in a JSON body (the {@code Content-Type} says JSON, or there is none: the step then sends {@code application/json}) the
         * value is escaped for a JSON string unless the {@code json} filter did it. Another body gets the value as it is.
         */
        public Step with(Map<String, String> variables) {
            Place bodyPlace = jsonBody(headers) ? Place.JSON_BODY : Place.BODY;
            return new Step(fill(name, variables, Place.TEXT), fill(url, variables, Place.URL), method, fill(headers, variables, Place.TEXT),
                    fill(body, variables, bodyPlace), timeoutSeconds, waitSeconds);
        }
    }

    /** Where a value goes, which decides how it is made safe there. */
    enum Place {
        /** The name and the headers: control characters removed. */
        TEXT,
        /** The address: control characters removed, percent-encoded. */
        URL,
        /** A JSON body: escaped for a JSON string. */
        JSON_BODY,
        /** Another body: as it is. */
        BODY
    }

    private static boolean jsonBody(String headers) {
        for (String[] header : headers(headers)) {
            if (header[0].equalsIgnoreCase("Content-Type")) {
                return header[1].toLowerCase(Locale.ROOT).contains("json");
            }
        }
        return true;
    }

    static String fill(String text, Map<String, String> variables, Place place) {
        if (text == null || !text.contains("{{")) {
            return text;
        }
        Matcher matcher = VARIABLE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = variables == null ? null : variables.get(matcher.group(1));
            value = value == null ? "" : value;
            boolean json = false;
            boolean url = false;
            for (String filter : matcher.group(2).split("\\|")) {
                String name = filterName(filter.strip());
                json |= name.equals("json");
                url |= name.equals("url");
                value = filter(value, filter.strip());
            }
            value = switch (place) {
                case TEXT -> withoutControls(value);
                case URL -> url ? withoutControls(value) : urlEncode(withoutControls(value));
                case JSON_BODY -> json ? value : jsonEscape(value);
                case BODY -> value;
            };
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String filterName(String filter) {
        int colon = filter.indexOf(':');
        return (colon < 0 ? filter : filter.substring(0, colon)).strip().toLowerCase(Locale.ROOT);
    }

    private static String withoutControls(String value) {
        StringBuilder out = new StringBuilder(value.length());
        value.codePoints().filter(c -> !Character.isISOControl(c)).forEach(out::appendCodePoint);
        return out.toString();
    }

    private static String urlEncode(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (byte b : value.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || "-._~/:@".indexOf(c) >= 0) {
                out.append((char) c);
            } else {
                out.append('%').append(String.format("%02X", c));
            }
        }
        return out.toString();
    }

    private static String filter(String value, String filter) {
        if (filter.isEmpty()) {
            return value;
        }
        int colon = filter.indexOf(':');
        String name = (colon < 0 ? filter : filter.substring(0, colon)).strip().toLowerCase(Locale.ROOT);
        String argument = colon < 0 ? "" : filter.substring(colon + 1).strip();
        return switch (name) {
            case "strip" -> !argument.isEmpty() && value.startsWith(argument) ? value.substring(argument.length()) : value;
            case "last" -> value.substring(value.lastIndexOf('/') + 1);
            case "json" -> jsonEscape(value);
            case "url" -> java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
            default -> {
                // a typo must not fail a release step (they run whatever happens): the value stays as it is
                log.warn("Unknown filter \"{}\" of a GPU step variable, ignored", name);
                yield value;
            }
        };
    }

    private static String jsonEscape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private GpuStepRunner() {
    }

    /**
     * @throws GpuException the address is not valid, the server is not reachable or answers with an error
     */
    public static void run(Step step) throws GpuException {
        URI uri;
        try {
            uri = URI.create(step.url() == null ? "" : step.url().strip());
        } catch (IllegalArgumentException e) {
            throw new GpuException("Not an address: " + step.url(), e);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null) {
            throw new GpuException("Not an http(s) address: " + step.url());
        }
        String method = step.method() == null || step.method().isBlank() ? "POST" : step.method().strip().toUpperCase(Locale.ROOT);
        boolean hasBody = step.body() != null && !step.body().isBlank() && !method.equals("GET");
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(Math.max(1, step.timeoutSeconds())))
                .method(method, hasBody ? HttpRequest.BodyPublishers.ofString(step.body()) : HttpRequest.BodyPublishers.noBody());
        boolean contentType = false;
        for (String[] header : headers(step.headers())) {
            try {
                builder.header(header[0], header[1]);
            } catch (IllegalArgumentException e) {
                throw new GpuException("Not a header: " + header[0], e);
            }
            contentType |= header[0].equalsIgnoreCase("Content-Type");
        }
        if (hasBody && !contentType) {
            builder.header("Content-Type", "application/json");
        }
        long start = System.nanoTime();
        int status;
        try {
            HttpResponse<InputStream> response = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            status = response.statusCode();
            try (InputStream body = response.body()) {
                body.readNBytes(MAX_ANSWER_BYTES);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw GpuException.cancelled();
        } catch (IOException e) {
            throw new GpuException("The step " + label(step, uri) + " failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
        }
        log.info("GPU step {} {} {}: {} in {} ms", label(step, uri), method, uri.getHost(), status, (System.nanoTime() - start) / 1_000_000);
        if (status < 200 || status >= 300) {
            throw new GpuException("The step " + label(step, uri) + " answered " + status);
        }
        if (step.waitSeconds() > 0) {
            try {
                Thread.sleep(step.waitSeconds() * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw GpuException.cancelled();
            }
        }
    }

    /**
     * Runs the steps in order and stops at the first failure (what loads a lock: the next step must not load a model on a full GPU).
     */
    public static void runAll(List<Step> steps) throws GpuException {
        for (int i = 0; i < steps.size(); i++) {
            try {
                run(steps.get(i));
            } catch (GpuException e) {
                if (e.isCancelled() || steps.size() == 1) {
                    throw e;
                }
                throw new GpuException("Step " + (i + 1) + " of " + steps.size() + ": " + e.getMessage(), e);
            }
        }
    }

    /**
     * Runs every step whatever happens to one of them (what frees a GPU: every container is to be stopped).
     *
     * @return the message of the first failure, null when all went well
     */
    public static String runAllRegardless(List<Step> steps) {
        String first = null;
        for (int i = 0; i < steps.size(); i++) {
            try {
                run(steps.get(i));
            } catch (GpuException e) {
                log.warn("GPU release step {} of {} failed: {}", i + 1, steps.size(), e.getMessage());
                if (first == null) {
                    first = steps.size() == 1 ? e.getMessage() : "Step " + (i + 1) + " of " + steps.size() + ": " + e.getMessage();
                }
            }
        }
        return first;
    }

    private static List<String[]> headers(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return text.lines()
                .map(line -> {
                    int colon = line.indexOf(':');
                    return colon > 0 ? new String[]{line.substring(0, colon).strip(), line.substring(colon + 1).strip()} : null;
                })
                .filter(h -> h != null && !h[0].isEmpty())
                .toList();
    }

    private static String label(Step step, URI uri) {
        return step.name() == null || step.name().isBlank() ? uri.getHost() : "\"" + step.name() + "\"";
    }
}
