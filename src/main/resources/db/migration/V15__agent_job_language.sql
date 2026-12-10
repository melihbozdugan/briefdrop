-- Persist the language active when an AI job was triggered, so background
-- workers can produce output in that language (LocaleContextHolder does not
-- carry over to worker threads). Existing rows keep the previous Turkish
-- behaviour via the column default.
ALTER TABLE agent_jobs ADD COLUMN IF NOT EXISTS language VARCHAR(10) NOT NULL DEFAULT 'tr';
