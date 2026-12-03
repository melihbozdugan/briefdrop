DELETE FROM reminders WHERE true;
DELETE FROM uploaded_files WHERE true;
DELETE FROM projects WHERE true;
DELETE FROM form_fields WHERE template_id IN (SELECT id FROM templates WHERE is_default = TRUE);
DELETE FROM templates WHERE is_default = TRUE;

-- 1. Web Design & Development Agency
INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Web Design & Development', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb, placeholder_text) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Company Logo', 'FILE', TRUE, 'Vector logos in SVG or AI format. Also upload PNG/JPG versions.', 1, '.svg,.ai,.eps,.png,.jpg,.jpeg,.webp', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Brand Colors', 'TEXT', TRUE, 'Hex codes or brand style guide. E.g. Primary: #6366f1, Secondary: #a855f7', 2, NULL, 1, 0, '#6366f1, #a855f7'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'About Us Copy', 'TEXT', TRUE, 'Company story, mission, and values. Minimum 200 words.', 3, NULL, 1, 0, 'We are a...'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Services List', 'TEXT', TRUE, 'List all services with short descriptions. If you have pricing, include it.', 4, NULL, 1, 0, '1. Web Design - ... 2. SEO - ...'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Team Photos', 'FILE', FALSE, 'Professional headshots or team group photo.', 5, '.png,.jpg,.jpeg,.webp', 10, 20, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Reference Websites', 'URL', TRUE, 'List 3-5 websites you like with notes on what you like about each.', 6, NULL, 1, 0, 'https://example.com - I like the hero section'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Domain & Hosting Access', 'PASSWORD', TRUE, 'Domain registrar URL, hosting control panel URL, username, and password.', 7, NULL, 1, 0, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'SSL Certificate', 'FILE', FALSE, 'SSL certificate files if you already have one.', 8, '.pem,.crt,.key,.pfx,.p12', 3, 5, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Email Accounts', 'TEXT', FALSE, 'List of email addresses to create: info@, support@, etc. and forwarding rules.', 9, NULL, 1, 0, 'info@example.com, support@example.com'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'SEO Keywords', 'TEXT', FALSE, 'Target keywords and locations you want to rank for.', 10, NULL, 1, 0, 'web design istanbul, custom software'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Web Design & Development' LIMIT 1), 'Deadline & Budget', 'TEXT', FALSE, 'Expected launch date and budget range.', 11, NULL, 1, 0, 'Launch by June, budget $3000-5000');

-- 2. Digital Marketing & Social Media Agency
INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Digital Marketing & Social Media', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb, placeholder_text) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Meta / Facebook Ads Access', 'FILE', TRUE, 'Screenshot of Meta Business Suite admin panel showing admin access.', 1, '.png,.jpg,.jpeg,.pdf', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Google Ads Access', 'FILE', TRUE, 'Screenshot of Google Ads account access or MCC link confirmation.', 2, '.png,.jpg,.jpeg,.pdf', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Previous Campaign Assets', 'FILE', FALSE, 'Previous ad creatives, banners, videos for reference.', 3, '.png,.jpg,.jpeg,.gif,.mp4,.mov,.pdf', 20, 100, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Brand Assets', 'FILE', TRUE, 'Logos, brand colors, fonts, brand guidelines PDF.', 4, '.svg,.ai,.pdf,.png,.jpg,.ttf,.otf,.woff,.woff2', 15, 50, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Product / Price Catalog', 'FILE', FALSE, 'Excel or CSV file with products, prices, stock levels.', 5, '.xlsx,.xls,.csv,.ods', 3, 20, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Target Audience Description', 'TEXT', TRUE, 'Detailed description of your ideal customer: age, location, interests, pain points.', 6, NULL, 1, 0, 'Age 25-40, Istanbul, interested in tech...'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Social Media Account Links', 'URL', TRUE, 'All social media URLs: Facebook, Instagram, TikTok, LinkedIn, Twitter, YouTube.', 7, NULL, 1, 0, 'https://instagram.com/yourbrand'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Campaign Goals & KPIs', 'TEXT', TRUE, 'What are you trying to achieve? Sales? Followers? Website traffic? What KPIs matter?', 8, NULL, 1, 0, 'Goal: 500 new followers/month, KPI: engagement rate > 3%'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Monthly Budget', 'NUMBER', TRUE, 'Monthly ad spend budget in your currency.', 9, NULL, 1, 0, '5000'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Digital Marketing & Social Media' LIMIT 1), 'Competitor Analysis', 'TEXT', FALSE, 'List your main competitors and what they are doing well/poorly.', 10, NULL, 1, 0, 'CompetitorA: strong on Instagram, weak on Google Ads');

-- 3. Accounting & Financial Advisory
INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Accounting & Financial Advisory', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb, placeholder_text) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Monthly Income Invoices', 'FILE', TRUE, 'All sales invoices for the period. PDF or scanned copies.', 1, '.pdf,.png,.jpg,.jpeg', 50, 25, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Monthly Expense Receipts', 'FILE', TRUE, 'All purchase invoices, receipts, and expense documents.', 2, '.pdf,.png,.jpg,.jpeg', 50, 25, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Bank Statements', 'FILE', TRUE, 'All bank account statements for the period in PDF format.', 3, '.pdf,.csv', 10, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Payroll / Attendance Sheets', 'FILE', FALSE, 'Employee attendance records and timesheets.', 4, '.pdf,.xlsx,.xls,.csv', 10, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'New Hire Documents', 'FILE', FALSE, 'Employment contracts, tax forms, insurance registrations for new employees.', 5, '.pdf,.png,.jpg,.doc,.docx', 20, 25, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Signature Circulars', 'FILE', TRUE, 'Official signature authorizations for bank and tax office.', 6, '.pdf,.png,.jpg', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Tax ID & Registration', 'FILE', TRUE, 'Tax registration documents, chamber of commerce registration.', 7, '.pdf,.png,.jpg', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Accounting & Financial Advisory' LIMIT 1), 'Notes for Accountant', 'TEXT', FALSE, 'Any special situations or notes the accountant should know about this period.', 8, NULL, 1, 0, 'We had an unusual large expense in March due to...');

-- 4. Video Production & Animation Studio
INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Video Production & Animation', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb, placeholder_text) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Raw Video Footage', 'FILE', TRUE, 'Upload raw, unedited video files. Use WeTransfer link if files are larger than 500 MB.', 1, '.mp4,.mov,.avi,.mkv,.webm', 30, 500, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Script / Storyboard', 'TEXT', TRUE, 'Full script, voiceover text, or storyboard document.', 2, NULL, 1, 0, 'Scene 1: ... Scene 2: ...'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Voiceover Audio', 'FILE', FALSE, 'MP3 or WAV files for voiceover narration.', 3, '.mp3,.wav,.aac,.ogg,.flac', 10, 100, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Reference / Moodboard Images', 'FILE', TRUE, 'Images showing the desired visual style, color palette, and mood.', 4, '.png,.jpg,.jpeg,.webp,.pdf', 20, 30, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Background Music', 'FILE', FALSE, 'Music tracks or license files for music to be used.', 5, '.mp3,.wav,.aac,.pdf', 10, 50, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Brand Assets', 'FILE', TRUE, 'Logo files, brand colors, fonts to overlay on the video.', 6, '.svg,.ai,.png,.ttf,.otf', 10, 20, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Video Specifications', 'TEXT', TRUE, 'Aspect ratio (16:9, 9:16, 1:1), resolution (1080p, 4K), duration, output format.', 7, NULL, 1, 0, '16:9, 1080p, 60 seconds, MP4'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Video Production & Animation' LIMIT 1), 'Deadline & Deliverables', 'TEXT', TRUE, 'When do you need the final video? What deliverables (YouTube, Instagram Reels, TikTok)?', 8, NULL, 1, 0, 'Final by May 15. Need: YouTube version + 3 Instagram Reels cuts');

-- 5. Law Firm & Immigration Consultancy
INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Law Firm & Immigration', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb, placeholder_text) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'ID / Passport Scan', 'FILE', TRUE, 'Clear scan or photo of national ID card (front and back) and passport bio page.', 1, '.pdf,.png,.jpg,.jpeg', 10, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Signed Power of Attorney', 'FILE', TRUE, 'Wet-signed and scanned power of attorney / vekaletname.', 2, '.pdf,.png,.jpg', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Criminal Record Check', 'FILE', FALSE, 'Official criminal record / adli sicil document.', 3, '.pdf,.png,.jpg', 3, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Residence / Address Proof', 'FILE', TRUE, 'E-devlet barkodlu ikametgah or utility bill showing current address.', 4, '.pdf,.png,.jpg', 3, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Case Background Summary', 'TEXT', TRUE, 'Brief description of your situation, case history, and what outcome you want.', 5, NULL, 1, 0, 'I need help with... The situation started when...'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Previous Legal Documents', 'FILE', FALSE, 'Previous court decisions, contracts, or correspondence related to the case.', 6, '.pdf,.png,.jpg,.doc,.docx', 20, 25, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Marriage / Family Documents', 'FILE', FALSE, 'Marriage certificate, birth certificates if relevant.', 7, '.pdf,.png,.jpg', 10, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Contact Information', 'TEXT', TRUE, 'Full name, phone number, alternative email, preferred contact method.', 8, NULL, 1, 0, 'Phone: +90..., Email: ..., Prefer WhatsApp'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'Law Firm & Immigration' LIMIT 1), 'Urgency Level', 'TEXT', TRUE, 'How urgent is this matter? Any upcoming deadlines or court dates?', 9, NULL, 1, 0, 'Deadline: March 30, 2026');

-- 6. HR & Recruitment Agency
INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'HR & Recruitment', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order, allowed_file_types, max_count, max_file_size_mb, placeholder_text) VALUES
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Updated CV / Resume', 'FILE', TRUE, 'Most recent CV in PDF format. Make sure it includes contact info.', 1, '.pdf,.doc,.docx', 3, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Portfolio / Work Samples', 'FILE', FALSE, 'Portfolio presentations, GitHub links, or project showcase files.', 2, '.pdf,.pptx,.ppt,.zip,.png,.jpg', 10, 50, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Reference Letters', 'FILE', FALSE, 'Signed reference letters from previous employers or managers.', 3, '.pdf,.png,.jpg', 5, 10, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Diploma & Certificates', 'FILE', TRUE, 'University diploma scans, language certificates, professional certifications.', 4, '.pdf,.png,.jpg', 10, 15, NULL),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Motivation Letter', 'TEXT', FALSE, 'Why are you interested in this position? What makes you a good fit?', 5, NULL, 1, 0, 'I am interested in this role because...'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Expected Salary', 'NUMBER', TRUE, 'Your expected monthly salary in the role currency.', 6, NULL, 1, 0, '15000'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Availability', 'TEXT', TRUE, 'When can you start? Current notice period?', 7, NULL, 1, 0, 'Available immediately / 2 weeks notice'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'LinkedIn / Website', 'URL', FALSE, 'Your LinkedIn profile URL or personal website.', 8, NULL, 1, 0, 'https://linkedin.com/in/yourname'),
    ((SELECT id FROM templates WHERE is_default = TRUE AND name = 'HR & Recruitment' LIMIT 1), 'Additional Notes', 'TEXT', FALSE, 'Anything else the recruiter should know? Relocation preferences, remote work, etc.', 9, NULL, 1, 0, 'Open to remote work, willing to relocate to Istanbul');
