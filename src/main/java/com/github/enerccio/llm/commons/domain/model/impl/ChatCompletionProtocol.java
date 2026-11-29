package com.github.enerccio.llm.commons.domain.model.impl;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A protocol that sends the prompt as the messages of a chat completion. */
@Entity
@Table(name = "protocols_chatcompletion")
public class ChatCompletionProtocol extends Protocol {

}