-- Raise the FREE plan's active project limit from 1 to 3.
-- Kept as a new migration so already-deployed databases (V6 applied) stay valid.
UPDATE plans
SET max_projects = 3
WHERE name = 'FREE';
