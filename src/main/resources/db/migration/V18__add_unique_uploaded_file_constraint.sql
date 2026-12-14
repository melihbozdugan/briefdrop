-- V15 is already used by the agent-job language migration in this repository,
-- so the unique upload constraint lives in the next free version.
-- Keep only the most recent row per (project_id, form_field_id) before adding
-- the constraint; older duplicate rows are superseded by the latest upload.

DELETE FROM uploaded_files older
USING uploaded_files newer
WHERE older.project_id = newer.project_id
  AND older.form_field_id = newer.form_field_id
  AND older.id < newer.id;

ALTER TABLE uploaded_files
    ADD CONSTRAINT uk_uploaded_files_project_field UNIQUE (project_id, form_field_id);
