-- Requirements domain (module: requirement). Projects and their feature areas.

CREATE TABLE projects
(
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_key varchar(32)  NOT NULL,
    name        varchar(200) NOT NULL,
    description text,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_projects_key UNIQUE (project_key),
    CONSTRAINT ck_projects_key_format CHECK (project_key ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT ck_projects_name_not_blank CHECK (btrim(name) <> '')
);

-- Feature areas belong to exactly one project (e.g. CHECKOUT, PAYMENT, LOYALTY).
CREATE TABLE feature_areas
(
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id  bigint       NOT NULL,
    code        varchar(32)  NOT NULL,
    name        varchar(200) NOT NULL,
    description text,
    CONSTRAINT fk_feature_areas_project FOREIGN KEY (project_id) REFERENCES projects (id),
    -- Also serves as the index for fk_feature_areas_project.
    CONSTRAINT uq_feature_areas_project_code UNIQUE (project_id, code),
    -- Target of the composite foreign key from user_stories: a story's feature area must belong
    -- to the story's own project.
    CONSTRAINT uq_feature_areas_project_id UNIQUE (project_id, id),
    CONSTRAINT ck_feature_areas_code_format CHECK (code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT ck_feature_areas_name_not_blank CHECK (btrim(name) <> '')
);
