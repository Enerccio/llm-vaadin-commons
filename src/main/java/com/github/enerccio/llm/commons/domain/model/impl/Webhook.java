package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.model.converter.EncryptedStringConverter;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventType;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An address of the user's that the application tells about events (a POST of JSON signed with the webhook's secret, see
 * {@code WebhookService}). The secret is stored encrypted with the installation key and shown to the user once. Table
 * {@code webhooks}.
 */
@Entity
@Table(name = "webhooks")
public class Webhook extends ExtendableEntity {

    private static final Gson GSON = new Gson();

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private boolean enabled;

    /** The key of the signature (HMAC-SHA256), encrypted. */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(length = 512)
    private String secret;

    /** http or https; never written to the log. */
    @ExtendedAttribute
    @Transient
    private String url;

    /** The codes of the events it is told about, a JSON array. */
    @ExtendedAttribute
    @Transient
    private String events;

    /** The hours of the scheduled events the user set, by the event's code, a JSON object; an event without one has its default. */
    @ExtendedAttribute
    @Transient
    private String hours;

    /**
     * The scheduled events sent already: the code of the event and the day (or the week's first day) it was sent for, a JSON
     * object. A scheduled event goes once a day (a week).
     */
    @ExtendedAttribute
    @Transient
    private String sent;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    /** The codes of the events it is told about (never {@code ping}), sorted. */
    public Set<String> getEventCodes() {
        Set<String> codes = new LinkedHashSet<>();
        if (events != null && !events.isBlank()) {
            List<String> list = GSON.fromJson(events, new TypeToken<List<String>>() {
            }.getType());
            if (list != null) {
                list.stream().filter(code -> code != null && !code.equals(WebhookEventType.PING.getCode())).forEach(codes::add);
            }
        }
        return codes;
    }

    public void setEventCodes(Set<String> codes) {
        events = codes == null ? null : GSON.toJson(new ArrayList<>(codes.stream()
                .filter(code -> code != null && !code.equals(WebhookEventType.PING.getCode())).sorted().toList()));
    }

    /** Whether it is on and told about the event ({@code ping} always). */
    public boolean wants(WebhookEventType event) {
        return wants(event.getCode());
    }

    /** Whether it is on and told about the event of the code ({@code ping} always). */
    public boolean wants(String code) {
        return enabled && (WebhookEventType.PING.getCode().equals(code) || getEventCodes().contains(code));
    }

    /**
     * The hour (0–23 of the user's day) of the scheduled event: the one the user set, else the event's default; {@code null} for an
     * event that is not scheduled.
     */
    public Integer getHour(WebhookEventType event) {
        Integer own = hoursMap().get(event.getCode());
        return own != null ? own : event.getDefaultHour();
    }

    /** Sets the hour of the scheduled event ({@code null}: its default); kept within 0–23. */
    public void setHour(WebhookEventType event, Integer hour) {
        setHour(event.getCode(), hour);
    }

    /** As {@link #setHour(WebhookEventType, Integer)}, by the event's code. */
    public void setHour(String code, Integer hour) {
        Map<String, Integer> map = hoursMap();
        if (hour == null) {
            map.remove(code);
        } else {
            map.put(code, Math.clamp(hour, 0, 23));
        }
        hours = map.isEmpty() ? null : GSON.toJson(map);
    }

    /** The hours the user set, by the event's code. */
    public Map<String, Integer> getHours() {
        return hoursMap();
    }

    private Map<String, Integer> hoursMap() {
        if (hours == null || hours.isBlank()) {
            return new LinkedHashMap<>();
        }
        Map<String, Integer> map = GSON.fromJson(hours, new TypeToken<LinkedHashMap<String, Integer>>() {
        }.getType());
        return map == null ? new LinkedHashMap<>() : map;
    }

    /** The day the scheduled event was last sent for, {@code null} when never. */
    public String getSentFor(WebhookEventType event) {
        return sentMap().get(event.getCode());
    }

    public void setSentFor(WebhookEventType event, String day) {
        setSentFor(event.getCode(), day);
    }

    /** As {@link #setSentFor(WebhookEventType, String)}, by the event's code. */
    public void setSentFor(String code, String day) {
        Map<String, String> map = sentMap();
        map.put(code, day);
        sent = GSON.toJson(map);
    }

    /** The marks of the scheduled events sent, by the event's code. */
    public Map<String, String> getSentMarks() {
        return sentMap();
    }

    private Map<String, String> sentMap() {
        if (sent == null || sent.isBlank()) {
            return new LinkedHashMap<>();
        }
        Map<String, String> map = GSON.fromJson(sent, new TypeToken<LinkedHashMap<String, String>>() {
        }.getType());
        return map == null ? new LinkedHashMap<>() : map;
    }
}
