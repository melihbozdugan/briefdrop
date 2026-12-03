ALTER TABLE users ADD COLUMN IF NOT EXISTS phone VARCHAR(30);
ALTER TABLE users ADD COLUMN IF NOT EXISTS company VARCHAR(200);

ALTER TABLE form_fields ADD COLUMN IF NOT EXISTS allowed_file_types VARCHAR(300);
ALTER TABLE form_fields ADD COLUMN IF NOT EXISTS max_count INT NOT NULL DEFAULT 1;
ALTER TABLE form_fields ADD COLUMN IF NOT EXISTS max_file_size_mb INT NOT NULL DEFAULT 10;
ALTER TABLE form_fields ADD COLUMN IF NOT EXISTS placeholder_text VARCHAR(500);

DELETE FROM reminders WHERE true;
DELETE FROM uploaded_files WHERE true;
DELETE FROM projects WHERE true;

DELETE FROM form_fields WHERE template_id IN (SELECT id FROM templates WHERE is_default = TRUE);
DELETE FROM templates WHERE is_default = TRUE;

INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Web Design Brief', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Company Logo', 'FILE', TRUE, 'Your brand logo in high resolution. SVG/PNG preferred.', 1, '.svg,.png,.jpg,.jpeg,.webp', 3, 10),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'About Us / Company Story', 'TEXT', TRUE, 'Tell your story. What does your company do? Who is your audience? Minimum 200 words.', 2, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Services & Products', 'TEXT', TRUE, 'List your main services or products with brief descriptions.', 3, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Brand Assets', 'FILE', FALSE, 'Typography files, brand guidelines PDF, brand colors palette.', 4, '.pdf,.zip,.png,.jpg,.svg,.ai,.eps,.ttf,.otf,.woff,.woff2', 10, 50),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Reference Websites', 'TEXT', TRUE, 'List 3-5 competitor or inspiration websites with URLs and what you like about each.', 5, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Hosting / Domain Access', 'PASSWORD', TRUE, 'FTP, hosting panel URL, username and password. Encrypted in transit.', 6, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Content & Images', 'FILE', TRUE, 'All page content (Word docs), team photos, office images, product photos.', 7, '.pdf,.doc,.docx,.txt,.md,.png,.jpg,.jpeg,.webp,.gif', 20, 100),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Social Media Links', 'TEXT', FALSE, 'Facebook, Instagram, LinkedIn, Twitter, YouTube URLs.', 8, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'SEO Keywords', 'TEXT', FALSE, 'Target keywords, location, or SEO notes the agency should know.', 9, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design Brief' LIMIT 1), 'Deadline & Budget', 'TEXT', FALSE, 'Expected launch date and approximate budget range.', 10, NULL, 1, 0);

INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Telegram Bot Setup', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Bot Token', 'PASSWORD', TRUE, 'Bot token from @BotFather. Keep this secure.', 1, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Bot Name & Username', 'TEXT', TRUE, 'The display name and @username you want for the bot.', 2, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Bot Description', 'TEXT', TRUE, 'Short description shown in the bot profile. Max 120 characters.', 3, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Bot Commands List', 'TEXT', TRUE, 'List all commands: /start, /help, etc. with descriptions of what each does.', 4, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'API Integration Keys', 'PASSWORD', FALSE, 'Any external API keys the bot needs (OpenAI, payment gateways, etc).', 5, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Bot Avatar', 'FILE', FALSE, 'Logo or icon for the bot. 512x512px PNG preferred.', 6, '.png,.jpg,.jpeg,.svg,.webp', 1, 5),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Auto-Reply Messages', 'TEXT', FALSE, 'Custom welcome message, error messages, and any templated replies.', 7, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Webhook URL or Polling', 'TEXT', FALSE, 'Preferred method: webhook URL or long polling?', 8, NULL, 1, 0),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Telegram Bot Setup' LIMIT 1), 'Admin Telegram IDs', 'TEXT', FALSE, 'Telegram user IDs of bot administrators for notifications.', 9, NULL, 1, 0);
