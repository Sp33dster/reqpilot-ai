-- Acceptance criterion ids are derived as <story_key>-AC<position> (e.g. US-LOY-01-AC1).
-- A story key with such a suffix would collide with a criterion id of another story,
-- so stable source references would no longer be unique within a project.
ALTER TABLE user_stories
    ADD CONSTRAINT ck_user_stories_key_not_criterion_id CHECK (story_key !~ '-AC[0-9]+$');
