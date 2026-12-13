-- Phase 1 infrastructure for share popover, short portal links, one-click ZIP
-- download and automatic reminders. All statements are idempotent so the
-- migration is safe on both PostgreSQL and H2 (PostgreSQL compatibility mode).

ALTER TABLE projects ADD COLUMN IF NOT EXISTS slug VARCHAR(100);
ALTER TABLE projects ADD COLUMN IF NOT EXISTS due_date DATE;
ALTER TABLE projects ADD COLUMN IF NOT EXISTS auto_reminder_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE projects ADD COLUMN IF NOT EXISTS last_reminder_sent_at TIMESTAMP;

-- Backfill existing rows so no project stays without a short-link slug.
-- The deterministic "project-<id>" form is guaranteed to be unique.
UPDATE projects
SET slug = CONCAT('project-', id)
WHERE slug IS NULL OR slug = '';

CREATE UNIQUE INDEX IF NOT EXISTS uk_projects_slug ON projects(slug);
