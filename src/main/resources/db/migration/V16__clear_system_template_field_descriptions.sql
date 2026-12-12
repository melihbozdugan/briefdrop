-- Ready-made (system) templates should not ship with implicit AI rules in the
-- field description. Clear only system template fields; user-created templates
-- (templates.user_id IS NOT NULL) and their hand-written rules stay untouched.
-- Idempotent: running it again simply clears nothing new.
UPDATE form_fields
SET description = NULL
WHERE template_id IN (
    SELECT id FROM templates
    WHERE user_id IS NULL AND is_default = TRUE
);
