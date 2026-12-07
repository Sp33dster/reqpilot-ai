-- Requirements domain (module: requirement). Existing, human-written user stories.
-- These are confirmed source facts (status CONFIRMED) or acknowledged drafts (status DRAFT),
-- never AI-generated content.

CREATE TABLE user_stories
(
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id      bigint       NOT NULL,
    feature_area_id bigint       NOT NULL,
    story_key       varchar(32)  NOT NULL,
    title           varchar(200) NOT NULL,
    description     text         NOT NULL,
    status          varchar(16)  NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT fk_user_stories_project FOREIGN KEY (project_id) REFERENCES projects (id),
    -- Composite key: the feature area must belong to the same project as the story.
    CONSTRAINT fk_user_stories_feature_area FOREIGN KEY (project_id, feature_area_id)
        REFERENCES feature_areas (project_id, id),
    -- Story keys are unique per project; also the index for queries by project.
    CONSTRAINT uq_user_stories_project_key UNIQUE (project_id, story_key),
    CONSTRAINT ck_user_stories_key_format CHECK (story_key ~ '^[A-Z][A-Z0-9]*(-[A-Z0-9]+)+$'),
    CONSTRAINT ck_user_stories_title_not_blank CHECK (btrim(title) <> ''),
    CONSTRAINT ck_user_stories_description_not_blank CHECK (btrim(description) <> ''),
    CONSTRAINT ck_user_stories_status CHECK (status IN ('DRAFT', 'CONFIRMED'))
);

-- Queries by project and feature area; also covers fk_user_stories_feature_area.
CREATE INDEX ix_user_stories_project_feature_area ON user_stories (project_id, feature_area_id);
