package com.github.enerccio.llm.commons.domain.service.gpu;

import java.util.*;

/**
 * What a lock needs the card to hold when the GPU has a card arbiter ({@link CardArbiterEndpoint}, gpu-control's {@code /gpu/lease}): the
 * ids of the models of its llama-server routers and the names of its containers. The arbiter unloads and stops everything else and makes
 * these ready before it grants the card.
 *
 * @param models     the model ids, sorted, without duplicates or blanks
 * @param containers the container names, sorted, without duplicates or blanks
 */
public record CardNeed(List<String> models, List<String> containers) {

    /** Nothing: the card is emptied for the holder. */
    public static final CardNeed NONE = new CardNeed(List.of(), List.of());

    /** A need; the lists are cleaned (stripped, blanks dropped, sorted, distinct). */
    public CardNeed {
        models = clean(models);
        containers = clean(containers);
    }

    /** The need written as the administrator writes it: names separated by commas or lines, variables allowed ({@code {{model}}}). */
    public static CardNeed parse(String models, String containers) {
        return new CardNeed(split(models), split(containers));
    }

    /** The need with the variables of a job filled in, as in a step ({@code {{model | strip:openai/}}}); a name that becomes empty is dropped. */
    public CardNeed with(Map<String, String> variables) {
        return new CardNeed(fill(models, variables), fill(containers, variables));
    }

    /** Whether it asks for nothing. */
    public boolean isEmpty() {
        return models.isEmpty() && containers.isEmpty();
    }

    private static List<String> fill(List<String> names, Map<String, String> variables) {
        return names.stream().map(name -> GpuStepRunner.fill(name, variables, GpuStepRunner.Place.TEXT)).toList();
    }

    private static List<String> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Arrays.asList(text.split("[,\\n\\r]+"));
    }

    private static List<String> clean(List<String> names) {
        if (names == null) {
            return List.of();
        }
        SortedSet<String> found = new TreeSet<>();
        for (String name : names) {
            if (name != null && !name.isBlank()) {
                found.add(name.strip());
            }
        }
        return List.copyOf(found);
    }
}
