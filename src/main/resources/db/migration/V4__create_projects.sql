CREATE TABLE templates (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT REFERENCES users(id),
    name VARCHAR(200) NOT NULL,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE form_fields (
    id BIGSERIAL PRIMARY KEY,
    template_id BIGINT NOT NULL REFERENCES templates(id) ON DELETE CASCADE,
    label VARCHAR(200) NOT NULL,
    field_type VARCHAR(30) NOT NULL,
    required BOOLEAN NOT NULL DEFAULT TRUE,
    description VARCHAR(500),
    sort_order INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE projects (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    template_id BIGINT NOT NULL REFERENCES templates(id),
    name VARCHAR(300) NOT NULL,
    magic_token VARCHAR(64) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_templates_user ON templates(user_id);
CREATE INDEX idx_form_fields_template ON form_fields(template_id);
CREATE INDEX idx_projects_user ON projects(user_id);
CREATE INDEX idx_projects_token ON projects(magic_token);

INSERT INTO templates (user_id, name, is_default) VALUES (NULL, 'Web Design Brief', TRUE);
INSERT INTO form_fields (template_id, label, field_type, required, description, sort_order) VALUES
    (1, 'Company Logo', 'FILE', TRUE, 'PNG, SVG or JPG — Max 10 MB', 1),
    (1, 'About Us Text', 'TEXT', TRUE, 'Describe your company, min 200 words', 2),
    (1, 'Reference Images', 'FILE', FALSE, 'Up to 5 screenshots or inspiration images', 3),
    (1, 'Hosting / Domain Credentials', 'TEXT', FALSE, 'FTP, hosting panel or domain login info', 4);
