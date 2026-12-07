-- Requirements domain (module: requirement). Acceptance criteria of existing user stories.
-- A criterion is part of its story: deleting a story deletes its criteria.

CREATE TABLE acceptance_criteria
(
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_story_id bigint      NOT NULL,
    position      smallint    NOT NULL,
    description   text        NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_acceptance_criteria_user_story FOREIGN KEY (user_story_id)
        REFERENCES user_stories (id) ON DELETE CASCADE,
    -- Stable order within a story; also the index for fk_acceptance_criteria_user_story.
    -- The criterion key is derived from it: <story_key>-AC<position>, e.g. US-LOY-01-AC1.
    CONSTRAINT uq_acceptance_criteria_story_position UNIQUE (user_story_id, position),
    CONSTRAINT ck_acceptance_criteria_position_positive CHECK (position > 0),
    CONSTRAINT ck_acceptance_criteria_description_not_blank CHECK (btrim(description) <> '')
);
