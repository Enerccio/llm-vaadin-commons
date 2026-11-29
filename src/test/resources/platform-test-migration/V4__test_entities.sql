-- the entities of the platform's own tests (test.entities): no application has these tables
CREATE TABLE test_shelves
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    name            varchar(255)
);
CREATE TABLE test_notes
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    name            varchar(255)
);
CREATE TABLE test_cards
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    name            varchar(255),
    shelf_id        bigint,
    see_also_id     bigint,
    note_id         bigint,
    pinned_shelf_id bigint
);
CREATE TABLE test_shelves_SEQ (next_val bigint);
CREATE TABLE test_notes_SEQ (next_val bigint);
CREATE TABLE test_cards_SEQ (next_val bigint);
INSERT INTO test_shelves_SEQ (next_val) VALUES (1);
INSERT INTO test_notes_SEQ (next_val) VALUES (1);
INSERT INTO test_cards_SEQ (next_val) VALUES (1);
